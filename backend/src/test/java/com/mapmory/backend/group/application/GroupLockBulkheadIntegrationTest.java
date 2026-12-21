package com.mapmory.backend.group.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;

import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.common.exception.CommonErrorCode;
import com.mapmory.backend.group.domain.TravelGroup;
import com.mapmory.backend.group.domain.TravelGroupRepository;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionRepository;
import com.mapmory.backend.travelrecord.api.ExpiringUrl;
import com.mapmory.backend.travelrecord.domain.ObjectKeys;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 잠긴 그룹 행을 기다리는 요청이 커넥션 풀을 다 쓰지 못하게 한다(벌크헤드, 문서 24).
 *
 * <p>그룹 행 장애 주입(12/21, 우테코 내부 서버): 잠긴 그룹을 기다리는 담기가 초당 10번이면 상관없는 앱 열기 성공률이 96.37%,
 * 20번이면 86.60%였다. 기다리는 요청이 잠금을 기다리는 동안 커넥션을 쥐기 때문이다(회원 행 12/6과 같은 숫자).
 * 같은 날 같은 앨범 동시 담기 30개(장애 주입 없음)는 150요청 모두 성공했다. 막으면서 평소 몰림은 그대로 성공해야 한다.
 *
 * <p>정한 것: 사용자 요청의 그룹 쓰기는 커넥션을 빌리기 전에 메모리 줄에서 기다린다. 그룹마다 3개, 전체 5개가 통과하고,
 * 1.5초 안에 못 들어가면 커넥션을 빌리지 않고 503 RETRY_LATER다. 배치(기록 삭제 뒤 앨범 정리, 비활성 회원 나가기)는 넣지 않는다.
 *
 * <p>테스트 DB의 잠금 대기 한도는 MySQL 기본(50초)이라, 다른 커넥션이 그룹 행을 쥐는 동안 기다리는 요청은 풀릴 때까지 기다린다.
 * 풀은 기본 10개, 커넥션 대기는 0.5초다(IntegrationTest). 기록·앨범은 잠그기 전에 모두 만들어 둔다.
 * 준비가 몰린 풀에서 커넥션을 기다리다 실패하면 확인하려는 것과 다른 이유로 깨진다.
 */
class GroupLockBulkheadIntegrationTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);
    private static final long HOLD_MILLIS = 3_000;

    @Autowired
    private AlbumService albumService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private GroupInvitationService groupInvitationService;

    @Autowired
    private GroupLeaveService groupLeaveService;

    @Autowired
    private TravelGroupRepository travelGroupRepository;

    @Autowired
    private TravelRecordRepository travelRecordRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private RegionRepository regionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final ExecutorService executor = Executors.newCachedThreadPool();
    private Region region;

    @BeforeEach
    void setUp() {
        willAnswer(invocation -> new ExpiringUrl("https://cdn.test/" + invocation.getArgument(0), 300))
                .given(recordMediaUrlService).createViewUrl(anyString());
        Long regionId = jdbcTemplate.queryForObject(
                "SELECT id FROM region WHERE region_type = 'PROVINCE' ORDER BY id LIMIT 1", Long.class);
        region = regionRepository.findById(regionId).orElseThrow();
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        executor.shutdownNow();
        executor.awaitTermination(10, TimeUnit.SECONDS);
    }

    @Test
    void 잠긴_그룹을_기다리는_요청이_몰려도_다른_그룹의_담기는_1초_안에_끝난다() throws Exception {
        Album locked = album();
        Album other = album();
        List<Long> waiting = records(locked, 10);
        Long otherRecord = record(other.owner());
        Future<?> holder = holdGroupLock(locked.groupId());
        List<Future<String>> waiters = addAtOnce(locked, waiting);
        Thread.sleep(700);

        long started = System.nanoTime();
        String outcome = outcomeOf(() -> albumService.addEntry(other.ownerId(), other.groupId(), other.albumId(), otherRecord));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        holder.get(10, TimeUnit.SECONDS);
        outcomes(waiters);
        assertThat(outcome).isEqualTo("OK");
        assertThat(elapsedMillis).as("잠긴 그룹의 대기가 커넥션을 다 쓰면 다른 그룹이 커넥션을 기다린다").isLessThan(1_000);
    }

    @Test
    void 잠긴_그룹은_3개만_잠금을_기다리고_나머지는_커넥션_없이_RETRY_LATER로_끝난다() throws Exception {
        Album locked = album();
        List<Long> waiting = records(locked, 10);
        Future<?> holder = holdGroupLock(locked.groupId());

        List<Future<String>> waiters = addAtOnce(locked, waiting);
        List<String> outcomes = outcomes(waiters);
        holder.get(10, TimeUnit.SECONDS);

        assertThat(outcomes).filteredOn("OK"::equals).hasSize(3);
        assertThat(outcomes).filteredOn("RETRY_LATER"::equals).hasSize(7);
    }

    @Test
    void 여러_그룹이_잠겨도_잠금을_기다리는_요청은_전체_5개까지다() throws Exception {
        Album first = album();
        Album second = album();
        List<Long> firstWaiting = records(first, 3);
        List<Long> secondWaiting = records(second, 3);
        Future<?> firstHolder = holdGroupLock(first.groupId());
        Future<?> secondHolder = holdGroupLock(second.groupId());

        List<Future<String>> waiters = new ArrayList<>(addAtOnce(first, firstWaiting));
        waiters.addAll(addAtOnce(second, secondWaiting));
        List<String> outcomes = outcomes(waiters);
        firstHolder.get(10, TimeUnit.SECONDS);
        secondHolder.get(10, TimeUnit.SECONDS);

        assertThat(outcomes).filteredOn("OK"::equals).hasSize(5);
        assertThat(outcomes).filteredOn("RETRY_LATER"::equals).hasSize(1);
    }

    @Test
    void 그룹을_잠그는_사용자_요청은_모두_같은_줄을_쓴다() throws Exception {
        Album locked = album();
        Member joiner = socialMember();
        String token = groupInvitationService.create(locked.ownerId(), locked.groupId()).getToken();
        Member leaver = socialMember();
        groupInvitationService.accept(leaver.getId(), groupInvitationService.create(locked.ownerId(), locked.groupId()).getToken());
        Long recordToOpen = record(locked.owner());
        List<Long> waiting = records(locked, 3);
        Future<?> holder = holdGroupLock(locked.groupId());
        List<Future<String>> queued = addAtOnce(locked, waiting);
        Thread.sleep(300);

        List<Future<String>> others = List.of(
                executor.submit(() -> outcomeOf(() -> albumService.open(locked.ownerId(), locked.groupId(), recordToOpen, "새 앨범", null))),
                executor.submit(() -> outcomeOf(() -> albumService.update(locked.ownerId(), locked.groupId(), locked.albumId(), "이름", null))),
                executor.submit(() -> outcomeOf(() -> groupService.rename(locked.ownerId(), locked.groupId(), "새 이름"))),
                executor.submit(() -> outcomeOf(() -> groupInvitationService.accept(joiner.getId(), token))),
                executor.submit(() -> outcomeOf(() -> {
                    groupLeaveService.leave(leaver.getId(), locked.groupId());
                    return null;
                })));
        List<String> outcomes = outcomes(others);
        holder.get(10, TimeUnit.SECONDS);
        outcomes(queued);

        assertThat(outcomes).as("앨범 열기, 앨범 바꾸기, 그룹 이름, 초대 수락, 나가기").containsOnly("RETRY_LATER");
    }

    // 내부 서버(커넥션 대기 1초)에서는 지금도 150요청 모두 성공했다. 테스트의 커넥션 대기는 0.5초라 지금은 일부가 풀 대기 초과다.
    // 줄을 메모리로 옮기면 커넥션 대기와 상관없이 모두 성공해야 한다.
    @Test
    void 평소_몰림_같은_앨범에_30개를_동시에_담으면_모두_성공한다() throws Exception {
        Album album = album();
        List<Long> records = records(album, 30);

        List<String> outcomes = outcomes(addAtOnce(album, records));

        assertThat(outcomes).containsOnly("OK");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM album_entry WHERE album_id = ?", Integer.class, album.albumId())).isEqualTo(31);
    }

    // 다른 커넥션에서 그룹 행을 HOLD_MILLIS 동안 잡는다(장애 주입의 DB 콘솔과 같다).
    private Future<?> holdGroupLock(Long groupId) throws InterruptedException {
        CountDownLatch locked = new CountDownLatch(1);
        Future<?> holder = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
            travelGroupRepository.findByIdForUpdate(groupId).orElseThrow();
            locked.countDown();
            try {
                Thread.sleep(HOLD_MILLIS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
        return holder;
    }

    private List<Long> records(Album album, int count) {
        List<Long> records = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            records.add(record(album.owner()));
        }
        return records;
    }

    private List<Future<String>> addAtOnce(Album album, List<Long> records) {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (Long recordId : records) {
            futures.add(executor.submit(() -> {
                start.await();
                return outcomeOf(() -> albumService.addEntry(album.ownerId(), album.groupId(), album.albumId(), recordId));
            }));
        }
        start.countDown();
        return futures;
    }

    private List<String> outcomes(List<Future<String>> futures) throws Exception {
        List<String> outcomes = new ArrayList<>();
        for (Future<String> future : futures) {
            outcomes.add(future.get(30, TimeUnit.SECONDS));
        }
        return outcomes;
    }

    private String outcomeOf(Callable<?> action) {
        try {
            action.call();
            return "OK";
        } catch (BusinessException exception) {
            return exception.getErrorCode() == CommonErrorCode.RETRY_LATER ? "RETRY_LATER" : exception.getErrorCode().toString();
        } catch (Exception exception) {
            return exception.getClass().getSimpleName();
        }
    }

    private Album album() {
        Member owner = socialMember();
        Long groupId = travelGroupRepository.save(TravelGroup.create("제주 가족", owner.getId(), LocalDateTime.now())).getId();
        Long albumId = albumService.open(owner.getId(), groupId, record(owner), "제주", null).id();
        return new Album(owner, groupId, albumId);
    }

    private Long record(Member member) {
        TravelRecord record = TravelRecord.of(member, region, "제주", "본문", LocalDate.of(2026, 3, 1), null, TODAY);
        record.synchronizeMedia(ObjectKeys.from(List.of("travel-records/" + member.getId() + "/" + UUID.randomUUID() + ".jpg")));
        return travelRecordRepository.save(record).getId();
    }

    private Member socialMember() {
        return memberRepository.save(
                Member.ofOAuth(AuthProvider.KAKAO, UUID.randomUUID().toString(), "회원", UUID.randomUUID()));
    }

    private record Album(Member owner, Long groupId, Long albumId) {

        Long ownerId() {
            return owner.getId();
        }
    }
}
