package com.mapmory.backend.mapsummary.web.dto;

import com.mapmory.backend.region.domain.RegionType;
import com.mapmory.backend.mapsummary.application.RegionMapSummary;
import com.mapmory.backend.mapsummary.application.MapColorLevel;
import java.util.List;

public record RegionMapSummaryResponse(
        Long regionId,
        String code,
        RegionType regionType,
        String name,
        long count,
        MapColorLevel level
) {

    public static List<RegionMapSummaryResponse> from(List<RegionMapSummary> summaries) {
        return summaries.stream()
                .map(RegionMapSummaryResponse::from)
                .toList();
    }

    public static RegionMapSummaryResponse from(RegionMapSummary summary) {
        return new RegionMapSummaryResponse(
                summary.regionId(),
                summary.regionCode(),
                summary.regionType(),
                summary.name(),
                summary.recordCount(),
                summary.level()
        );
    }
}
