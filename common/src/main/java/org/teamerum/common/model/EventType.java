package org.teamerum.common.model;

/**
 * aircraft.events / flight_events.type 의 값 (D15).
 * 이름 변경/삭제는 계약 변경, 추가만 허용
 */
public enum EventType {
    TAKEOFF,
    LANDING,
    AIRPORT_ENTER,
    AIRPORT_EXIT,
    EMERGENCY_SQUAWK,
    RAPID_DESCENT,
    SIGNAL_LOST
}
