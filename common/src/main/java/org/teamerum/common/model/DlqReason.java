package org.teamerum.common.model;

public enum DlqReason {
    PARSE_ERROR,
    INVALID_ICAO24,
    LAT_LON_RANGE,
    NULL_ISLAND,
    FUTURE_TIMESTAMP,
    IMPLIED_SPEED_TOO_HIGH,
    TOO_LATE,
    INTERNAL_ERROR
}
