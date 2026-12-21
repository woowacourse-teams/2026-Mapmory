package com.mapmory.backend.group.application;

import com.mapmory.backend.common.exception.BulkheadFullException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * 그룹 행을 잠그는 사용자 요청이 커넥션을 빌리기 전에 서는 메모리 줄(벌크헤드, 문서 24, ADR 0037).
 *
 * <p>잠긴 그룹 행을 기다리는 요청은 잠금 대기 동안 커넥션을 쥔다. 기다리는 요청이 초당 10번이면 풀(10개)이 바닥나
 * 상관없는 API까지 실패했다(12/21 그룹 행 장애 주입, 앱 열기 96.37%). 그래서 잠금까지 가는 요청 수를 그룹마다, 그리고 전체로 묶고,
 * 나머지는 커넥션 없이 여기서 기다린다. 기다리는 시간이 지나면 저장을 시작하지 않은 채 503 RETRY_LATER다.
 *
 * <p>호출하는 쪽은 트랜잭션을 열기 전에 부른다. 트랜잭션 안에서 부르면 이미 커넥션을 쥔 채 기다리게 되어 뜻이 없다.
 * 배치(기록 삭제 뒤 앨범 정리, 비활성 회원 나가기)는 몰리지 않아 쓰지 않는다.
 *
 * <p>서버 한 대의 메모리에서 센다. 서버가 여러 대면 그룹당 한도가 서버 수만큼 늘어난다(로드맵 3-1).
 */
@Component
public class GroupLockBulkhead {

    static final String NAME = "group-lock";

    private final Semaphore total;
    private final ConcurrentHashMap<Long, Slot> perGroup = new ConcurrentHashMap<>();
    private final int perGroupPermits;
    private final long waitNanos;

    public GroupLockBulkhead(GroupLockBulkheadProperties properties) {
        this.total = new Semaphore(properties.total(), true);
        this.perGroupPermits = properties.perGroup();
        this.waitNanos = properties.waitLimit().toNanos();
    }

    /**
     * 줄을 통과하면 action을 실행하고, 끝나면 자리를 돌려준다. 먼저 온 순서대로 통과한다.
     */
    public <T> T call(Long groupId, Supplier<T> action) {
        long started = System.nanoTime();
        long deadline = started + waitNanos;
        Slot slot = join(groupId);
        try {
            acquire(slot.semaphore, deadline, started);
            try {
                acquire(total, deadline, started);
                try {
                    return action.get();
                } finally {
                    total.release();
                }
            } finally {
                slot.semaphore.release();
            }
        } finally {
            leave(groupId);
        }
    }

    public void run(Long groupId, Runnable action) {
        call(groupId, () -> {
            action.run();
            return null;
        });
    }

    /**
     * 어느 그룹인지 트랜잭션 안에서야 아는 요청(초대 수락: 초대 코드로 그룹을 찾는다)용. 전체 자리를 먼저 받고,
     * 그룹을 알게 되면 {@link Ticket#enterGroup}으로 그룹 자리를 받는다.
     *
     * <p>그룹을 찾으려고 트랜잭션 밖에서 한 번 더 읽으면 요청 하나가 커넥션을 두 번 빌린다. 커밋 뒤 거짓 실패를 막으려고
     * 지킨 "커넥션 한 번"(ADR 0036)이 깨진다. 대신 그룹 자리는 커넥션을 쥔 채 기다리는데, 전체 자리를 먼저 받았으므로
     * 이렇게 쥐는 커넥션도 전체 수(total) 안에 든다.
     *
     * <p>다른 요청은 그룹 → 전체, 이 요청은 전체 → 그룹 순서로 받는다. 순서가 엇갈려도 모두 기한이 있는 대기라
     * 서로 영원히 막히지 않고, 최악이면 기한에 RETRY_LATER다.
     */
    public Ticket enterTotalFirst() {
        long started = System.nanoTime();
        long deadline = started + waitNanos;
        acquire(total, deadline, started);
        return new Ticket(started, deadline);
    }

    public final class Ticket implements AutoCloseable {

        private final long started;
        private final long deadline;
        private Long groupId;
        private Slot slot;

        private Ticket(long started, long deadline) {
            this.started = started;
            this.deadline = deadline;
        }

        public void enterGroup(Long groupId) {
            if (slot != null) {
                throw new IllegalStateException("그룹 자리를 이미 받았다");
            }
            Slot joined = join(groupId);
            try {
                acquire(joined.semaphore, deadline, started);
            } catch (RuntimeException exception) {
                leave(groupId);
                throw exception;
            }
            this.groupId = groupId;
            this.slot = joined;
        }

        @Override
        public void close() {
            try {
                if (slot != null) {
                    slot.semaphore.release();
                    leave(groupId);
                }
            } finally {
                total.release();
            }
        }
    }

    // 그룹마다 자리를 쓰는 요청 수를 세어, 아무도 없으면 지운다. 그룹이 늘어도 맵이 자라지 않는다.
    private Slot join(Long groupId) {
        return perGroup.compute(groupId, (id, slot) -> {
            Slot joined = slot == null ? new Slot(new Semaphore(perGroupPermits, true)) : slot;
            joined.users++;
            return joined;
        });
    }

    private void leave(Long groupId) {
        perGroup.computeIfPresent(groupId, (id, slot) -> --slot.users == 0 ? null : slot);
    }

    private static void acquire(Semaphore semaphore, long deadline, long started) {
        long remaining = deadline - System.nanoTime();
        try {
            if (remaining > 0 && semaphore.tryAcquire(remaining, TimeUnit.NANOSECONDS)) {
                return;
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        throw new BulkheadFullException(NAME, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
    }

    // users는 perGroup.compute 안에서만 바뀐다(키마다 원자적).
    private static final class Slot {

        private final Semaphore semaphore;
        private int users;

        private Slot(Semaphore semaphore) {
            this.semaphore = semaphore;
        }
    }
}
