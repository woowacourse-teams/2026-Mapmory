package com.mapmory.backend.statistics.infrastructure;

public interface TravelStatisticsSummaryQueryResult {

    long getRecordCount();

    long getMediaCount();

    long getVisitedKoreaDistrictCount();
}
