package com.mapmory.backend.admin.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.exception.MemberErrorCode;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionRepository;
import com.mapmory.backend.travelrecord.domain.ObjectKeys;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 관리자 회원 목록·상세의 응답, 순서, 페이징을 고정한다.
 *
 * <p>기록 조회를 admin 리포지토리에서 travelrecord 창구로 옮기기 전후에 같은 결과인지 보는 특성 테스트다.
 * 그래서 서비스의 공개 메서드만 부르고, 기록·사진 수는 실제 DB로 확인한다.
 */
@DisplayName("관리자 회원 조회")
class AdminMemberServiceIntegrationTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);

    @Autowired
    private AdminMemberService adminMemberService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private TravelRecordRepository travelRecordRepository;

    @Autowired
    private RegionRepository regionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Region region;

    @BeforeEach
    void setUpRegion() {
        Long provinceId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM region WHERE region_type = 'PROVINCE'", Long.class);
        region = regionRepository.findById(provinceId).orElseThrow();
    }

    @Test
    @DisplayName("회원 목록은 가입 최신순으로 페이지를 나누고, 회원마다 기록 수를 붙이며 기록이 없으면 0이다")
    void listsMembersNewestFirstWithRecordCounts() {
        Member first = member("특성817 첫째");
        Member second = member("특성817 둘째");
        Member third = member("특성817 셋째");
        record(first, 2);
        record(first, 0);
        record(third, 1);

        AdminMemberListResponse firstPage = adminMemberService.getMembers("특성817", null, 0, 2);
        AdminMemberListResponse secondPage = adminMemberService.getMembers("특성817", null, 1, 2);

        assertThat(firstPage.members())
                .extracting(AdminMemberListResponse.MemberItem::id,
                        AdminMemberListResponse.MemberItem::displayName,
                        AdminMemberListResponse.MemberItem::travelRecordCount)
                .containsExactly(
                        tuple(third.getId(), "특성817 셋째", 1L),
                        tuple(second.getId(), "특성817 둘째", 0L));
        assertThat(secondPage.members())
                .extracting(AdminMemberListResponse.MemberItem::id,
                        AdminMemberListResponse.MemberItem::travelRecordCount)
                .containsExactly(tuple(first.getId(), 2L));
        assertThat(firstPage.page()).isZero();
        assertThat(firstPage.size()).isEqualTo(2);
        assertThat(firstPage.totalElements()).isEqualTo(3);
        assertThat(firstPage.totalPages()).isEqualTo(2);
        assertThat(secondPage.page()).isEqualTo(1);
    }

    @Test
    @DisplayName("회원 상세는 기록을 최신순으로 사진 수와 함께 페이지로 주고, 전체 기록 수와 전체 사진 수를 붙인다")
    void detailListsRecordsNewestFirstWithPhotoCounts() {
        Member member = member("특성817 상세");
        Member other = member("특성817 다른 회원");
        TravelRecord oldest = record(member, 2);
        TravelRecord middle = record(member, 0);
        TravelRecord newest = record(member, 1);
        record(other, 3);

        AdminMemberDetailResponse firstPage = adminMemberService.getMemberDetail(member.getId(), 0, 2);
        AdminMemberDetailResponse secondPage = adminMemberService.getMemberDetail(member.getId(), 1, 2);

        assertThat(firstPage.member().id()).isEqualTo(member.getId());
        assertThat(firstPage.member().displayName()).isEqualTo("특성817 상세");
        assertThat(firstPage.totalTravelRecords()).isEqualTo(3);
        assertThat(firstPage.totalPhotos()).isEqualTo(3);
        assertThat(firstPage.travelRecords())
                .extracting(AdminMemberDetailResponse.TravelRecordItem::id,
                        AdminMemberDetailResponse.TravelRecordItem::photoCount)
                .containsExactly(tuple(newest.getId(), 1L), tuple(middle.getId(), 0L));
        assertThat(secondPage.travelRecords())
                .extracting(AdminMemberDetailResponse.TravelRecordItem::id,
                        AdminMemberDetailResponse.TravelRecordItem::photoCount)
                .containsExactly(tuple(oldest.getId(), 2L));
        assertThat(firstPage.page()).isZero();
        assertThat(firstPage.size()).isEqualTo(2);
        assertThat(firstPage.totalElements()).isEqualTo(3);
        assertThat(firstPage.totalPages()).isEqualTo(2);
    }

    @Test
    @DisplayName("기록이 없는 회원의 상세는 빈 목록과 0을 준다")
    void detailOfMemberWithoutRecords() {
        Member member = member("특성817 빈 회원");

        AdminMemberDetailResponse detail = adminMemberService.getMemberDetail(member.getId(), 0, 20);

        assertThat(detail.travelRecords()).isEmpty();
        assertThat(detail.totalTravelRecords()).isZero();
        assertThat(detail.totalPhotos()).isZero();
        assertThat(detail.totalElements()).isZero();
        assertThat(detail.totalPages()).isZero();
    }

    @Test
    @DisplayName("없는 회원의 상세는 MEMBER_NOT_FOUND다")
    void detailOfUnknownMember() {
        assertThatThrownBy(() -> adminMemberService.getMemberDetail(Long.MAX_VALUE, 0, 20))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(MemberErrorCode.MEMBER_NOT_FOUND));
    }

    private Member member(String name) {
        return memberRepository.save(Member.of(name, UUID.randomUUID()));
    }

    // 기록은 하나씩 따로 저장해 생성 순서대로 id가 커진다. createdAt이 같으면 id 내림차순이 순서를 정한다.
    // 사진 없는 기록은 이제 새로 만들 수 없지만 예전 기록으로 남아 있어 그대로 만든다.
    private TravelRecord record(Member member, int photoCount) {
        TravelRecord record = TravelRecord.of(member, region, "관리자 기록", "본문", TODAY, null, TODAY);
        if (photoCount > 0) {
            record.synchronizeMedia(ObjectKeys.from(IntStream.range(0, photoCount)
                    .mapToObj(i -> "travel-records/" + member.getId() + "/" + UUID.randomUUID() + ".jpg")
                    .toList()));
        }
        return travelRecordRepository.save(record);
    }
}
