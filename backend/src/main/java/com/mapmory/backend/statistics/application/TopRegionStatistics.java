package com.mapmory.backend.statistics.application;

import com.mapmory.backend.region.domain.RegionType;

public record TopRegionStatistics(
        Long regionId,
        String code,
        RegionType regionType,
        String name,
        long recordCount
) {
}
