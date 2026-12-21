package com.mapmory.backend.travelrecord.infrastructure;

import com.mapmory.backend.tag.TagService;
import com.mapmory.backend.travelrecord.api.RegionRecordCount;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 지도 요약이 쓰는 지역별 기록 수. 태그를 주면 먼저 이 회원의 태그인지 확인한다.
 * 남의 태그와 없는 태그를 구분하지 않고 둘 다 {@code TAG_NOT_FOUND}다(존재를 드러내지 않는다).
 */
@Component
public class RegionRecordCounter {

    private final RegionRecordCountRepository regionRecordCountRepository;
    private final TagService tagService;

    RegionRecordCounter(RegionRecordCountRepository regionRecordCountRepository, TagService tagService) {
        this.regionRecordCountRepository = regionRecordCountRepository;
        this.tagService = tagService;
    }

    public List<RegionRecordCount> count(Long memberId, Long tagId) {
        if (tagId != null) {
            tagService.getOwnedTag(memberId, tagId);
        }
        return regionRecordCountRepository.countByRegion(memberId, tagId).stream()
                .map(row -> new RegionRecordCount(row.getRegionId(), row.getRecordCount()))
                .toList();
    }
}
