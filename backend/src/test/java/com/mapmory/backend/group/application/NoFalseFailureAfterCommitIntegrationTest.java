package com.mapmory.backend.group.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;

import com.mapmory.backend.IntegrationTest;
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
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * 그룹 쓰기는 커밋한 뒤 커넥션을 다시 빌리지 않는다. 그래서 "저장됐는데 실패 응답"이 생기지 않는다. (문서 21, #801 보완)
 *
 * <p>#800은 응답을 커밋 뒤에 새 읽기 트랜잭션으로 만들었다. 그 읽기가 커넥션을 못 빌리면(풀 10개가 다 쓰이는 중) 1초 뒤 503이지만
 * 쓰기는 이미 커밋돼 있다. 개발 서버 동시 담기 30개에서 3건(#803 뒤 0·1건). 앨범 열기라면 다시 누를 때 앨범이 하나 더 생긴다.
 *
 * <p>재현: 요청 하나(이 테스트의 스레드)에서 커넥션을 두 번째로 빌리면 Hikari의 풀 대기 초과와 같은 예외를 던진다.
 * 구현 방식(어떤 메서드가 읽는지)에 묶이지 않게 커넥션을 빌리는 곳에 건다.
 *
 * <p>DataSource를 감싸는 설정을 이 클래스에만 두므로 이 클래스는 컨텍스트를 따로 띄운다. 감싼 것은 가장 바깥이라
 * 모니터링 프록시와 Hikari는 그대로다. 이 테스트가 정한 범위({@link #withOneConnection}) 밖에서는 아무 일도 하지 않는다.
 */
@Import(NoFalseFailureAfterCommitIntegrationTest.OneBorrowPerRequest.class)
class NoFalseFailureAfterCommitIntegrationTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);
    private static final ThreadLocal<int[]> BORROWS = new ThreadLocal<>();

    @Autowired
    private AlbumService albumService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private GroupInvitationService groupInvitationService;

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

    private Region region;
    private Member owner;
    private Long groupId;

    @BeforeEach
    void setUp() throws Exception {
        willAnswer(invocation -> new ExpiringUrl("https://cdn.test/" + invocation.getArgument(0), 300))
                .given(recordMediaUrlService).createViewUrl(anyString());
        Long regionId = jdbcTemplate.queryForObject(
                "SELECT id FROM region WHERE region_type = 'PROVINCE' ORDER BY id LIMIT 1", Long.class);
        region = regionRepository.findById(regionId).orElseThrow();
        owner = socialMember();
        groupId = travelGroupRepository.save(TravelGroup.create("도쿄 가족", owner.getId(), LocalDateTime.now())).getId();
    }

    @AfterEach
    void tearDown() {
        BORROWS.remove();
    }

    @Test
    void 앨범을_열면_두_번째_커넥션이_없어도_성공하고_앨범은_하나다() {
        Long recordId = record(owner);

        AlbumDetail detail = withOneConnection(() -> albumService.open(owner.getId(), groupId, recordId, "도쿄", null));

        assertThat(detail.name()).isEqualTo("도쿄");
        assertThat(detail.entries()).hasSize(1);
        assertThat(count("SELECT COUNT(*) FROM album WHERE group_id = ?", groupId)).isEqualTo(1);
        assertThat(borrowed()).isEqualTo(1);
    }

    @Test
    void 앨범에_담으면_두_번째_커넥션이_없어도_성공하고_항목은_하나다() {
        Long albumId = albumService.open(owner.getId(), groupId, record(owner), "도쿄", null).id();
        Long recordId = record(owner);

        AlbumEntryResult result = withOneConnection(() -> albumService.addEntry(owner.getId(), groupId, albumId, recordId));

        assertThat(result.created()).isTrue();
        assertThat(result.detail().entries()).hasSize(2);
        assertThat(count("SELECT COUNT(*) FROM album_entry WHERE album_id = ? AND travel_record_id = ?", albumId, recordId))
                .isEqualTo(1);
        assertThat(borrowed()).isEqualTo(1);
    }

    @Test
    void 앨범을_바꾸면_두_번째_커넥션이_없어도_성공하고_바뀐_이름을_돌려준다() {
        Long albumId = albumService.open(owner.getId(), groupId, record(owner), "도쿄", null).id();

        AlbumDetail detail = withOneConnection(() -> albumService.update(owner.getId(), groupId, albumId, "도쿄 봄", null));

        assertThat(detail.name()).isEqualTo("도쿄 봄");
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM album WHERE id = ?", String.class, albumId))
                .isEqualTo("도쿄 봄");
        assertThat(borrowed()).isEqualTo(1);
    }

    @Test
    void 그룹_이름을_바꾸면_두_번째_커넥션이_없어도_성공하고_바뀐_이름을_돌려준다() {
        GroupDetail detail = withOneConnection(() -> groupService.rename(owner.getId(), groupId, "오사카 가족"));

        assertThat(detail.name()).isEqualTo("오사카 가족");
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM travel_group WHERE id = ?", String.class, groupId))
                .isEqualTo("오사카 가족");
        assertThat(borrowed()).isEqualTo(1);
    }

    @Test
    void 초대를_수락하면_두_번째_커넥션이_없어도_성공하고_멤버는_한_번_들어간다() {
        String token = groupInvitationService.create(owner.getId(), groupId).getToken();
        Member joiner = socialMember();

        GroupDetail detail = withOneConnection(() -> groupInvitationService.accept(joiner.getId(), token));

        assertThat(detail.members()).extracting(GroupDetail.MemberView::memberId).contains(joiner.getId());
        assertThat(count("SELECT COUNT(*) FROM group_member WHERE group_id = ? AND member_id = ?", groupId, joiner.getId()))
                .isEqualTo(1);
        assertThat(borrowed()).isEqualTo(1);
    }

    // 이 스레드에서 커넥션을 한 번만 빌릴 수 있게 하고 실행한다. 두 번째부터는 풀 대기 초과다.
    private <T> T withOneConnection(Supplier<T> action) {
        BORROWS.set(new int[]{0});
        try {
            return action.get();
        } finally {
            int[] borrows = BORROWS.get();
            BORROWS.remove();
            lastBorrowed = borrows[0];
        }
    }

    private int lastBorrowed;

    private int borrowed() {
        return lastBorrowed;
    }

    private int count(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, Integer.class, args);
    }

    private Long record(Member member) {
        TravelRecord record = TravelRecord.of(member, region, "도쿄", "본문", LocalDate.of(2026, 3, 1), null, TODAY);
        record.synchronizeMedia(ObjectKeys.from(
                List.of("travel-records/" + member.getId() + "/" + UUID.randomUUID() + "-a.jpg")));
        return travelRecordRepository.save(record).getId();
    }

    private Member socialMember() {
        return memberRepository.save(
                Member.ofOAuth(AuthProvider.KAKAO, UUID.randomUUID().toString(), "회원", UUID.randomUUID()));
    }

    @TestConfiguration
    static class OneBorrowPerRequest {

        @Bean
        static BeanPostProcessor oneBorrowPerRequestDataSource() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof DataSource dataSource && !(bean instanceof OneBorrowDataSource)) {
                        return new OneBorrowDataSource(dataSource);
                    }
                    return bean;
                }
            };
        }
    }

    // 범위 안에서 두 번째로 빌리면 Hikari의 풀 대기 초과와 같은 예외를 던진다.
    static class OneBorrowDataSource extends DelegatingDataSource {

        OneBorrowDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws SQLException {
            int[] borrows = BORROWS.get();
            if (borrows != null && ++borrows[0] > 1) {
                throw new SQLTransientConnectionException(
                        "HikariPool-1 - Connection is not available, request timed out after 1000ms (test)");
            }
            return super.getConnection();
        }
    }
}
