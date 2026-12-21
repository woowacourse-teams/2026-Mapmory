package com.mapmory.backend.travelrecord.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willReturn;

import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.auth.application.AuthService;
import com.mapmory.backend.auth.application.model.LoginResult;
import com.mapmory.backend.auth.application.model.SocialIdentity;
import com.mapmory.backend.auth.application.model.SocialProvider;
import com.mapmory.backend.auth.token.refresh.RefreshTokenService;
import com.mapmory.backend.auth.token.refresh.RotatedRefreshToken;
import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.group.application.AlbumService;
import com.mapmory.backend.group.domain.TravelGroup;
import com.mapmory.backend.group.domain.TravelGroupRepository;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.member.application.MemberService;
import com.mapmory.backend.tag.TagService;
import com.mapmory.backend.travelrecord.api.ExpiringUrl;
import com.mapmory.backend.upload.api.S3StorageProperties;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 기록 저장이 회원 행을 먼저 잠가도(#805) 같은 회원 행을 쓰는 다른 흐름이 깨지지 않는지 실제 DB로 확인한다.
 *
 * <p>회원 행을 잠그는 흐름은 예전에 순서가 엇갈려 데드락이 났다(#579, #714 → #730). 저장의 잠금 순서는
 * 회원 X → 기록 INSERT(회원·지역 FK 공유 잠금) → 사진 INSERT → 태그 공유 잠금 → 알림 아웃박스다.
 * 아래 흐름은 모두 회원을 먼저 잡거나(태그 만들기, refresh, 탈퇴) 회원을 아예 잠그지 않는다(그룹 흐름은 그룹 → 회원).
 * 그래서 겹쳐도 한쪽이 기다리기만 해야 한다.
 *
 * <p>잠금을 넣기 전에도 통과해야 하는 테스트다. 넣은 뒤에도 통과해야 "깨지면 안 되는 것"을 지킨 것이다.
 * 한 번으로는 겹치지 않을 수 있어 여러 번 동시에 출발시킨다. 테스트 메서드에 트랜잭션을 두지 않는다.
 */
class RecordCreateLockSideEffectIntegrationTest extends IntegrationTest {

    private static final int ROUNDS = 20;
    private static final String OK = "OK";
    private static final long PROD_LOCK_WAIT_MILLIS = 1_000;

    @Autowired
    private TravelRecordService travelRecordService;

    @Autowired
    private TagService tagService;

    @Autowired
    private AlbumService albumService;

    @Autowired
    private TravelGroupRepository travelGroupRepository;

    @Autowired
    private AuthService authService;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private MemberService memberService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private S3StorageProperties s3StorageProperties;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        willReturn(true).given(uploadedObjectChecker).exists(anyString());
        willAnswer(invocation -> new ExpiringUrl("https://cdn.test/" + invocation.getArgument(0), 300))
                .given(recordMediaUrlService).createViewUrl(anyString());
    }

    @Test
    void 저장과_태그_만들기가_같은_회원에게_동시에_와도_둘_다_성공한다() throws Exception {
        List<String> failures = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            Member member = socialMember();
            Long attachedTag = tagService.create(member, "가족").getId();

            List<String> outcomes = runAtOnce(List.of(
                    () -> travelRecordService.create(member, command(member, 2, List.of(attachedTag))),
                    () -> tagService.create(member, "친구")));

            recordIfFailed(failures, round, outcomes);
        }

        assertThat(failures).as("%d번 중 실패한 경우", ROUNDS).isEmpty();
    }

    @Test
    void 저장과_refresh_회전이_동시에_와도_둘_다_성공하고_세션이_남는다() throws Exception {
        List<String> failures = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            LoginResult login = kakaoLogin(700_001L + round);
            Member member = memberOf(700_001L + round);
            List<Optional<RotatedRefreshToken>> rotated = new ArrayList<>();

            List<String> outcomes = runAtOnce(List.of(
                    () -> travelRecordService.create(member, command(member, 2, List.of())),
                    () -> rotated.add(refreshTokenService.rotate(login.tokens().refreshToken()))));

            if (!outcomes.stream().allMatch(OK::equals) || rotated.isEmpty() || rotated.getFirst().isEmpty()) {
                failures.add("round %d: %s rotated=%s".formatted(round, outcomes, rotated));
            }
        }

        assertThat(failures).as("%d번 중 실패한 경우", ROUNDS).isEmpty();
    }

    @Test
    void 저장과_앨범_담기가_같은_회원에게_동시에_와도_데드락_없이_둘_다_성공한다() throws Exception {
        List<String> failures = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            Member member = socialMember();
            Long groupId = travelGroupRepository.save(
                    TravelGroup.create("제주 가족", member.getId(), LocalDateTime.now())).getId();
            Long albumId = albumService.open(member.getId(), groupId, savedRecord(member), null, null).id();
            Long recordToAdd = savedRecord(member);

            List<String> outcomes = runAtOnce(List.of(
                    () -> travelRecordService.create(member, command(member, 2, List.of())),
                    () -> albumService.addEntry(member.getId(), groupId, albumId, recordToAdd)));

            recordIfFailed(failures, round, outcomes);
        }

        assertThat(failures).as("%d번 중 실패한 경우", ROUNDS).isEmpty();
    }

    @Test
    void 저장과_탈퇴가_동시에_와도_데드락_없이_탈퇴되고_저장은_성공하거나_INACTIVE_MEMBER다() throws Exception {
        List<String> failures = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            Member member = socialMember();

            List<String> outcomes = runAtOnce(List.of(
                    () -> travelRecordService.create(member, command(member, 2, List.of())),
                    () -> {
                        memberService.withdraw(member.getId());
                        return null;
                    }));

            boolean saveOk = List.of(OK, "INACTIVE_MEMBER").contains(outcomes.get(0));
            boolean withdrawn = memberRepository.findById(member.getId()).orElseThrow().isWithdrawn();
            if (!saveOk || !OK.equals(outcomes.get(1)) || !withdrawn) {
                failures.add("round %d: %s withdrawn=%s".formatted(round, outcomes, withdrawn));
            }
        }

        assertThat(failures).as("%d번 중 실패한 경우", ROUNDS).isEmpty();
    }

    @Test
    void 한_회원의_행이_잠겨_있어도_다른_회원의_저장은_기다리지_않는다() throws Exception {
        Member locked = socialMember();
        Member other = socialMember();
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<?> holder = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                memberRepository.findByIdForUpdate(locked.getId()).orElseThrow();
                lockHeld.countDown();
                try {
                    if (!release.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("잠금을 풀라는 신호가 오지 않았다");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(lockHeld.await(5, TimeUnit.SECONDS)).isTrue();

            long started = System.nanoTime();
            CreatedTravelRecord created = travelRecordService.create(other, command(other, 2, List.of()));
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

            assertThat(created.replayed()).isFalse();
            assertThat(elapsedMillis).as("다른 회원의 잠금을 기다리면 안 된다").isLessThan(PROD_LOCK_WAIT_MILLIS);
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void 사진_100장_저장과_같은_회원의_refresh가_겹쳐도_refresh는_운영_잠금_대기_한도_1초_안에_끝난다() throws Exception {
        // 테스트 DB에는 운영의 innodb_lock_wait_timeout=1이 없어 기다린 시간을 직접 잰다.
        List<String> failures = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            LoginResult login = kakaoLogin(800_001L + round);
            Member member = memberOf(800_001L + round);
            List<Long> refreshMillis = new ArrayList<>();

            List<String> outcomes = runAtOnce(List.of(
                    () -> travelRecordService.create(member, command(member, 100, List.of())),
                    () -> {
                        long started = System.nanoTime();
                        Optional<RotatedRefreshToken> rotated = refreshTokenService.rotate(login.tokens().refreshToken());
                        refreshMillis.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
                        return rotated.orElseThrow();
                    }));

            if (!outcomes.stream().allMatch(OK::equals)
                    || refreshMillis.isEmpty() || refreshMillis.getFirst() >= PROD_LOCK_WAIT_MILLIS) {
                failures.add("round %d: %s refreshMillis=%s".formatted(round, outcomes, refreshMillis));
            }
        }

        assertThat(failures).as("%d번 중 실패한 경우", ROUNDS).isEmpty();
    }

    private void recordIfFailed(List<String> failures, int round, List<String> outcomes) {
        if (!outcomes.stream().allMatch(OK::equals)) {
            failures.add("round " + round + ": " + outcomes);
        }
    }

    // 모든 스레드가 준비된 뒤 한꺼번에 실행하고, 각 결과를 OK, 에러 코드 또는 예외 이름으로 돌려준다.
    private List<String> runAtOnce(List<Callable<?>> actions) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(actions.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        for (Callable<?> action : actions) {
            results.add(executor.submit(() -> {
                start.await();
                try {
                    action.call();
                    return OK;
                } catch (BusinessException exception) {
                    return exception.getErrorCode().toString();
                } catch (RuntimeException exception) {
                    return exception.getClass().getSimpleName();
                }
            }));
        }
        start.countDown();
        List<String> outcomes = new ArrayList<>();
        try {
            for (Future<String> result : results) {
                outcomes.add(result.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            // 시간 초과나 데드락으로 중간에 빠져나가도 남은 스레드가 커넥션을 쥔 채 다음 라운드로 넘어가지 않게 한다.
            results.forEach(result -> result.cancel(true));
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private TravelRecordCommand command(Member member, int photoCount, List<Long> tagIds) {
        List<String> keys = IntStream.range(0, photoCount)
                .mapToObj(i -> s3StorageProperties.travelRecordsDirectory() + member.getId() + "/" + UUID.randomUUID() + ".jpg")
                .toList();
        return new TravelRecordCommand("JP", null, null, "도쿄 여행", "본문",
                LocalDate.of(2026, 8, 1), null, keys, tagIds, null);
    }

    private Long savedRecord(Member member) {
        return travelRecordService.create(member, command(member, 1, List.of())).travelRecord().getId();
    }

    private Member socialMember() {
        return memberRepository.save(
                Member.ofOAuth(AuthProvider.KAKAO, UUID.randomUUID().toString(), "회원", UUID.randomUUID()));
    }

    private LoginResult kakaoLogin(long kakaoId) {
        willReturn(new SocialIdentity(String.valueOf(kakaoId), "소현")).given(kakaoIdentityAdapter).verify(anyString());
        return authService.loginWithSocial(SocialProvider.KAKAO, "kakao-id-token", null);
    }

    private Member memberOf(long kakaoId) {
        return memberRepository.findByProviderAndProviderId(AuthProvider.KAKAO, String.valueOf(kakaoId)).orElseThrow();
    }
}
