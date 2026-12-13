package org.teamerum.common.model;

/** Kafka 토픽과 컨슈머 그룹 이름의 단일 출처 (SPEC 7장). 문자열을 다른 곳에 하드코딩하지 않는다. */
public final class Topics {
    private Topics() {}

    public static final String RAW = "aircraft.raw";
    public static final String CLEAN = "aircraft.clean";
    public static final String STATE = "aircraft.state";
    public static final String EVENTS = "aircraft.events";
    public static final String DLQ = "aircraft.dlq";

    public static final String GROUP_PROCESSOR = "track-processor";
    public static final String GROUP_SINK_REDIS = "sink-redis";
    public static final String GROUP_SINK_MYSQL_CLEAN = "sink-mysql-clean";
    public static final String GROUP_SINK_MYSQL_EVENTS = "sink-mysql-events";
    public static final String GROUP_AGENT_INVESTIGATOR = "agent-investigator";

    /** api 인스턴스마다 서로 다른 그룹(브로드캐스트 소비). */
    public static String apiStateGroup(String instanceId) {
        return "api-state-" + instanceId;
    }
}
