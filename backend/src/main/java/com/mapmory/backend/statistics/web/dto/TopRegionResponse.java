package com.mapmory.backend.statistics.web.dto;

import com.mapmory.backend.region.domain.RegionType;
import com.mapmory.backend.statistics.application.TopRegionStatistics;

public record TopRegionResponse(
        Long regionId,
        String code,
        RegionType regionType,
        String name,
        long recordCount
) {

    public static TopRegionResponse from(TopRegionStatistics statistics) {
        return new TopRegionResponse(
                statistics.regionId(),
                statistics.code(),
                statistics.regionType(),
                statistics.name(),
                statistics.recordCount()
        );
    }
}
