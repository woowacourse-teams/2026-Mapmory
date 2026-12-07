package com.mapmory.backend.statistics.infrastructure;

public interface TopRegionQueryResult {

    Long getRegionId();

    String getRegionCode();

    String getRegionType();

    String getName();

    long getRecordCount();
}
