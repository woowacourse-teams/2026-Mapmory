package com.mapmory.backend.travelrecord.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;

import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.recordmedia.ExpiringUrl;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionRepository;
import com.mapmory.backend.support.SqlStatementCounter;
import com.mapmory.backend.tag.Tag;
import com.mapmory.backend.tag.TagErrorCode;
import com.mapmory.backend.tag.TagRepository;
import com.mapmory.backend.travelrecord.api.RecordBrief;
import com.mapmory.backend.travelrecord.api.RecordView;
import com.mapmory.backend.travelrecord.api.RegionRecordCount;
import com.mapmory.backend.travelrecord.api.TravelRecordQuery;
import com.mapmory.backend.travelrecord.domain.ObjectKeys;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class TravelRecordQueryServiceTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);

    @Autowired
    private TravelRecordQuery travelRecordQuery;

    @Autowired
    private TravelRecordRepository travelRecordRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private RegionRepository regionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TagRepository tagRepository;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Member jisu;
    private Region region;

    @BeforeEach
    void setUp() {
        willAnswer(invocation -> new ExpiringUrl("https://cdn.test/" + invocation.getArgument(0), 300))
                .given(recordMediaUrlService).createViewUrl(anyString());
        jisu = memberRepository.save(Member.of("지수", UUID.randomUUID()));
        Long provinceId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM region WHERE region_type = 'PROVINCE'", Long.class);
        region = regionRepository.findById(provinceId).orElseThrow();
    }

    @Test
    void 내_기록이면_요약을_주고_남의_기록이면_빈_값이다() {
        Member minho = memberRepository.save(Member.of("민호", UUID.randomUUID()));
        TravelRecord record = record(jisu, LocalDate.of(2026, 3, 1), null, "a.jpg", "b.jpg");

        assertThat(travelRecordQuery.findOwned(record.getId(), jisu.getId())).hasValueSatisfying(brief -> {
            assertThat(brief.memberId()).isEqualTo(jisu.getId());
            assertThat(brief.regionId()).isEqualTo(region.getId());
            assertThat(brief.photoCount()).isEqualTo(2);
        });
        assertThat(travelRecordQuery.findOwned(record.getId(), minho.getId())).isEmpty();
        assertThat(travelRecordQuery.findOwned(Long.MAX_VALUE, jisu.getId())).isEmpty();
    }

    @Test
    void 요약의_종료일은_없으면_시작일이고_사진이_없으면_표지도_없다() {
        TravelRecord record = record(jisu, LocalDate.of(2026, 3, 1), null);

        RecordBrief brief = travelRecordQuery.briefsOf(List.of(record.getId())).getFirst();

        assertThat(brief.endDate()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(brief.photoCount()).isZero();
        assertThat(brief.cover()).isNull();
    }

    @Test
    void 표지는_썸네일이_있으면_썸네일을_서명한다() {
        TravelRecord record = record(jisu, LocalDate.of(2026, 3, 1), null, "a.jpg");
        jdbcTemplate.update("UPDATE record_media SET thumb_key = 'thumbs/a.jpg' WHERE travel_record_id = ?",
                record.getId());

        RecordBrief brief = travelRecordQuery.briefsOf(List.of(record.getId())).getFirst();

        assertThat(brief.cover().url()).contains("thumbs/a.jpg");
    }

    @Test
    void 사진마다_썸네일_주소는_썸네일이_있으면_썸네일을_없으면_원본을_서명하고_보기_주소는_원본이다() {
        TravelRecord record = record(jisu, LocalDate.of(2026, 3, 1), null, "a.jpg", "b.jpg");
        jdbcTemplate.update("UPDATE record_media SET thumb_key = 'thumbs/a.webp' WHERE travel_record_id = ? AND sort_order = 0",
                record.getId());

        RecordView view = travelRecordQuery.viewsOf(List.of(record.getId())).getFirst();

        assertThat(view.photos().get(0).viewUrl().url()).contains("a.jpg").doesNotContain("thumbs");
        assertThat(view.photos().get(0).thumbnailUrl().url()).contains("thumbs/a.webp");
        assertThat(view.photos().get(1).viewUrl().url()).contains("b.jpg");
        assertThat(view.photos().get(1).thumbnailUrl().url()).contains("b.jpg");
    }

    @Test
    void 없는_id는_오류_없이_빠지고_사진은_정렬_순서대로다() {
        TravelRecord record = record(jisu, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 3), "c.jpg", "a.jpg", "b.jpg");

        List<RecordView> views = travelRecordQuery.viewsOf(List.of(record.getId(), Long.MAX_VALUE));

        assertThat(views).singleElement().satisfies(view -> {
            assertThat(view.endDate()).isEqualTo(LocalDate.of(2026, 3, 3));
            assertThat(view.photos()).extracting(RecordView.PhotoView::sortOrder).containsExactly(0, 1, 2);
            assertThat(view.photos().getFirst().viewUrl().url()).contains("c.jpg");
        });
    }

    @Test
    void 기록이_몇_개든_SQL_수는_같다() {
        List<Long> one = List.of(record(jisu, LocalDate.of(2026, 3, 1), null, "one.jpg").getId());
        List<Long> ten = IntStream.range(0, 10)
                .mapToObj(i -> record(memberRepository.save(Member.of("회원" + i, UUID.randomUUID())),
                        LocalDate.of(2026, 3, 1), null, "p" + i + ".jpg").getId())
                .toList();
        SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);

        long forOne = counter.count(() -> travelRecordQuery.viewsOf(one));
        long forTen = counter.count(() -> travelRecordQuery.viewsOf(ten));

        assertThat(forTen).isEqualTo(forOne).isEqualTo(2);
        assertThat(counter.count(() -> travelRecordQuery.briefsOf(ten))).isEqualTo(2);
    }

    @Nested
    @DisplayName("지역별 기록 수를 셀 때")
    class CountsByRegion {

        private Region district;

        @BeforeEach
        void setUpDistrict() {
            Long districtId = jdbcTemplate.queryForObject(
                    "SELECT MIN(id) FROM region WHERE region_type = 'DISTRICT'", Long.class);
            district = regionRepository.findById(districtId).orElseThrow();
        }

        @Test
        @DisplayName("이 회원의 기록을 저장된 지역별로만 세고, 위 지역으로 올려 세지 않는다")
        void countsByStoredRegionWithoutRollup() {
            Member minho = memberRepository.save(Member.of("민호", UUID.randomUUID()));
            record(jisu, LocalDate.of(2026, 3, 1), null);
            record(jisu, LocalDate.of(2026, 3, 2), null);
            recordIn(jisu, district);
            record(minho, LocalDate.of(2026, 3, 1), null);

            List<RegionRecordCount> counts = travelRecordQuery.countsByRegion(jisu.getId(), null);

            assertThat(counts).containsExactlyInAnyOrder(
                    new RegionRecordCount(region.getId(), 2),
                    new RegionRecordCount(district.getId(), 1));
        }

        @Test
        @DisplayName("태그를 주면 그 태그가 붙은 기록만 센다")
        void countsOnlyTaggedRecords() {
            Tag family = tagRepository.save(Tag.of(jisu, "가족"));
            Tag friends = tagRepository.save(Tag.of(jisu, "친구"));
            tag(record(jisu, LocalDate.of(2026, 3, 1), null), family);
            tag(recordIn(jisu, district), family);
            tag(record(jisu, LocalDate.of(2026, 3, 2), null), friends);
            record(jisu, LocalDate.of(2026, 3, 3), null);

            List<RegionRecordCount> counts = travelRecordQuery.countsByRegion(jisu.getId(), family.getId());

            assertThat(counts).containsExactlyInAnyOrder(
                    new RegionRecordCount(region.getId(), 1),
                    new RegionRecordCount(district.getId(), 1));
        }

        @Test
        @DisplayName("다른 회원의 태그면 세지 않고 TAG_NOT_FOUND다")
        void rejectsTagOfOtherMember() {
            Member minho = memberRepository.save(Member.of("민호", UUID.randomUUID()));
            Tag minhoTag = tagRepository.save(Tag.of(minho, "민호 태그"));
            tag(record(minho, LocalDate.of(2026, 3, 1), null), minhoTag);

            assertThatThrownBy(() -> travelRecordQuery.countsByRegion(jisu.getId(), minhoTag.getId()))
                    .isInstanceOfSatisfying(BusinessException.class, exception ->
                            assertThat(exception.getErrorCode()).isEqualTo(TagErrorCode.TAG_NOT_FOUND));
        }

        @Test
        @DisplayName("없는 태그면 TAG_NOT_FOUND다")
        void rejectsUnknownTag() {
            assertThatThrownBy(() -> travelRecordQuery.countsByRegion(jisu.getId(), Long.MAX_VALUE))
                    .isInstanceOfSatisfying(BusinessException.class, exception ->
                            assertThat(exception.getErrorCode()).isEqualTo(TagErrorCode.TAG_NOT_FOUND));
        }
    }

    @Test
    @DisplayName("사진 수는 이 회원의 기록에 달린 사진을 모두 센다")
    void countsMediaOfMemberRecords() {
        Member minho = memberRepository.save(Member.of("민호", UUID.randomUUID()));
        record(jisu, LocalDate.of(2026, 3, 1), null, "a.jpg", "b.jpg");
        record(jisu, LocalDate.of(2026, 3, 2), null, "c.jpg");
        record(minho, LocalDate.of(2026, 3, 1), null, "d.jpg");

        assertThat(travelRecordQuery.countMedia(jisu.getId())).isEqualTo(3);
    }

    // 사진 없는 기록은 이제 새로 만들 수 없지만(사진 1장 이상) 예전 기록으로 남아 있다. 그래서 사진이 없으면 붙이지 않는다.
    private TravelRecord record(Member member, LocalDate startDate, LocalDate endDate, String... fileNames) {
        TravelRecord record = TravelRecord.of(member, region, "도쿄", "본문", startDate, endDate, TODAY);
        if (fileNames.length > 0) {
            record.synchronizeMedia(ObjectKeys.from(IntStream.range(0, fileNames.length)
                    .mapToObj(i -> "travel-records/" + member.getId() + "/" + UUID.randomUUID() + "-" + fileNames[i])
                    .toList()));
        }
        return travelRecordRepository.save(record);
    }

    private TravelRecord recordIn(Member member, Region recordRegion) {
        return travelRecordRepository.save(
                TravelRecord.of(member, recordRegion, "제주", "본문", LocalDate.of(2026, 3, 1), null, TODAY));
    }

    // 테스트는 트랜잭션 밖에서 돌아 지연 로딩 컬렉션을 고칠 수 없으므로 연결 행을 직접 넣는다.
    private void tag(TravelRecord record, Tag tag) {
        jdbcTemplate.update("INSERT INTO travel_record_tag (travel_record_id, tag_id) VALUES (?, ?)",
                record.getId(), tag.getId());
    }
}
