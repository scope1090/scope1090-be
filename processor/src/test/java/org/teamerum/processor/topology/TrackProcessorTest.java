package org.teamerum.processor.topology;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.state.KeyValueStore;
import org.apache.kafka.streams.test.TestRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.teamerum.common.Json;
import org.teamerum.common.geo.AirportIndex;
import org.teamerum.common.model.AircraftEvent;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.DlqEnvelope;
import org.teamerum.common.model.DlqReason;
import org.teamerum.common.model.EventType;
import org.teamerum.common.model.Phase;
import org.teamerum.common.model.StateFlag;
import org.teamerum.common.model.Topics;
import org.teamerum.processor.TestProcessorProperties;
import org.teamerum.processor.TrackProcessorMetrics;
import org.teamerum.processor.domain.TrackContext;

class TrackProcessorTest {

    private static final long EVENT_MS = 1_700_000_000_000L;
    private static final long INGEST_MS = EVENT_MS + 1000;
    private static final long MIN_MS = 60_000L;
    private static final long DAY_MS = 24 * 60 * MIN_MS;

    @TempDir Path stateDir;

    private SimpleMeterRegistry registry;
    private TopologyTestDriver driver;
    private TestInputTopic<String, String> raw;
    private TestOutputTopic<String, String> clean;
    private TestOutputTopic<String, String> state;
    private TestOutputTopic<String, String> events;
    private TestOutputTopic<String, String> dlq;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        Properties config = new Properties();
        config.put(StreamsConfig.APPLICATION_ID_CONFIG, "track-processor-test");
        config.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        config.put(StreamsConfig.STATE_DIR_CONFIG, stateDir.toString());
        config.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        config.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        driver =
                new TopologyTestDriver(
                        TopologyConfig.build(
                                TestProcessorProperties.defaults(),
                                new TrackProcessorMetrics(registry),
                                airports()),
                        config);
        raw = driver.createInputTopic(Topics.RAW, new StringSerializer(), new StringSerializer());
        clean =
                driver.createOutputTopic(
                        Topics.CLEAN, new StringDeserializer(), new StringDeserializer());
        state =
                driver.createOutputTopic(
                        Topics.STATE, new StringDeserializer(), new StringDeserializer());
        events =
                driver.createOutputTopic(
                        Topics.EVENTS, new StringDeserializer(), new StringDeserializer());
        dlq =
                driver.createOutputTopic(
                        Topics.DLQ, new StringDeserializer(), new StringDeserializer());
    }

    @AfterEach
    void tearDown() {
        driver.close();
    }

    private static AircraftReport.Builder base() {
        return AircraftReport.builder()
                .icao24("abc123")
                .lat(37.5)
                .lon(127.0)
                .tsEventMs(EVENT_MS)
                .tsIngestMs(INGEST_MS)
                .source(AircraftReport.SOURCE_ADSB_FI);
    }

    private void send(AircraftReport report) {
        raw.pipeInput(report.icao24(), Json.toJson(report));
    }

    private AircraftState readState() {
        return Json.fromJson(state.readValue(), AircraftState.class);
    }

    private DlqEnvelope readDlq() {
        return Json.fromJson(dlq.readValue(), DlqEnvelope.class);
    }

    private double dropped(DlqReason reason) {
        return registry.get("processor.dropped").tag("reason", reason.name()).counter().count();
    }

    private AircraftReport at(String icao24, long ingestMs) {
        return base().icao24(icao24).tsEventMs(ingestMs - 1000).tsIngestMs(ingestMs).build();
    }

    private KeyValueStore<String, byte[]> ctxStore() {
        return driver.getKeyValueStore(TopologyConfig.STORE_TRACK_CTX);
    }

    private List<TestRecord<String, String>> tombstonesOf(String icao24) {
        return state.readRecordsToList().stream()
                .filter(r -> r.getValue() == null && icao24.equals(r.getKey()))
                .toList();
    }

    // ---- 정상 경로 ----

    @Test
    void 정상_점은_clean과_state에_같은_내용으로_나온다() {
        send(base().altBaroFt(35000).gsKt(450.0).vrateFpm(0).onGround(false).build());

        assertThat(clean.getQueueSize()).isEqualTo(1L);
        assertThat(state.getQueueSize()).isEqualTo(1L);
        AircraftState cleanState = Json.fromJson(clean.readValue(), AircraftState.class);
        AircraftState stateState = readState();
        assertThat(cleanState)
                .usingRecursiveComparison()
                .ignoringFields("late")
                .isEqualTo(stateState);
        assertThat(stateState.icao24()).isEqualTo("abc123");
        assertThat(stateState.phase()).isEqualTo(Phase.CRUISE);
        assertThat(dlq.isEmpty()).isTrue();
        assertThat(events.isEmpty()).isTrue();
    }

    @Test
    void clean에는_late_false가_있고_state에는_late가_없다() {
        send(base().altBaroFt(35000).onGround(false).build());

        assertThat(clean.readValue()).contains("\"late\":false");
        assertThat(state.readValue()).doesNotContain("late");
    }

    @Test
    void 출력_키는_icao24이고_타임스탬프는_입력의_ts_ingest_ms와_같다() {
        send(base().altBaroFt(35000).onGround(false).build());

        TestRecord<String, String> out = state.readRecord();

        assertThat(out.getKey()).isEqualTo("abc123");
        assertThat(out.getRecordTime().toEpochMilli()).isEqualTo(INGEST_MS);
    }

    @Test
    void 헤더_emit_wall_ms와_schema_version만_입력에서_출력으로_복사된다() {
        Headers headers = new RecordHeaders();
        headers.add("emit_wall_ms", "1700000000500".getBytes(StandardCharsets.UTF_8));
        headers.add("schema_version", "1".getBytes(StandardCharsets.UTF_8));
        headers.add("trace", "x".getBytes(StandardCharsets.UTF_8));
        AircraftReport report = base().altBaroFt(35000).onGround(false).build();

        raw.pipeInput(
                new TestRecord<>(
                        report.icao24(),
                        Json.toJson(report),
                        headers,
                        Instant.ofEpochMilli(INGEST_MS)));

        for (TestRecord<String, String> out :
                new TestRecord[] {clean.readRecord(), state.readRecord()}) {
            assertThat(
                            new String(
                                    out.getHeaders().lastHeader("emit_wall_ms").value(),
                                    StandardCharsets.UTF_8))
                    .isEqualTo("1700000000500");
            assertThat(
                            new String(
                                    out.getHeaders().lastHeader("schema_version").value(),
                                    StandardCharsets.UTF_8))
                    .isEqualTo("1");
            assertThat(out.getHeaders().lastHeader("trace")).isNull();
        }
    }

    @Test
    void 범위_밖_고도와_속도는_제거되고_플래그가_붙는다() {
        send(base().altBaroFt(70000).gsKt(3000.0).onGround(false).build());

        AircraftState out = readState();

        assertThat(out.altBaroFt()).isNull();
        assertThat(out.gsKt()).isNull();
        assertThat(out.flags()).containsExactly(StateFlag.ALT_SUSPECT, StateFlag.SPEED_SUSPECT);
    }

    @Test
    void on_ground가_없고_낮고_느리면_true로_추정하고_phase는_GROUND다() {
        send(base().altBaroFt(50).gsKt(10.0).build());

        AircraftState out = readState();

        assertThat(out.onGround()).isTrue();
        assertThat(out.phase()).isEqualTo(Phase.GROUND);
        assertThat(out.flags()).containsExactly(StateFlag.ON_GROUND_INFERRED);
    }

    @Test
    void 상승_중이면_phase는_CLIMB이다() {
        send(base().altBaroFt(10000).vrateFpm(1500).onGround(false).build());

        assertThat(readState().phase()).isEqualTo(Phase.CLIMB);
    }

    @Test
    void 같은_항공기의_다음_점에서도_firstSeenMs는_처음_관측_시각이다() {
        send(base().altBaroFt(10000).onGround(false).build());
        send(
                base().tsEventMs(EVENT_MS + 5000)
                        .tsIngestMs(INGEST_MS + 5000)
                        .altBaroFt(10100)
                        .onGround(false)
                        .build());

        AircraftState first = readState();
        AircraftState second = readState();

        assertThat(first.firstSeenMs()).isEqualTo(EVENT_MS);
        assertThat(second.firstSeenMs()).isEqualTo(EVENT_MS);
        assertThat(second.tsEventMs()).isEqualTo(EVENT_MS + 5000);
    }

    @Test
    void 항공기마다_firstSeenMs가_따로다() {
        send(base().icao24("abc123").altBaroFt(10000).onGround(false).build());
        send(
                base().icao24("def456")
                        .tsEventMs(EVENT_MS + 10_000)
                        .tsIngestMs(INGEST_MS + 10_000)
                        .altBaroFt(10000)
                        .onGround(false)
                        .build());

        assertThat(readState().firstSeenMs()).isEqualTo(EVENT_MS);
        assertThat(readState().firstSeenMs()).isEqualTo(EVENT_MS + 10_000);
    }

    @Test
    void 처리한_점은_track_ctx에_저장된다() {
        send(base().altBaroFt(10000).onGround(false).build());

        KeyValueStore<String, byte[]> store =
                driver.getKeyValueStore(TopologyConfig.STORE_TRACK_CTX);
        TrackContext ctx = TrackContextCodec.deserialize(store.get("abc123"));

        assertThat(ctx.firstSeenMs()).isEqualTo(EVENT_MS);
        assertThat(ctx.lastTsEventMs()).isEqualTo(EVENT_MS);
        assertThat(ctx.lastLat()).isEqualTo(37.5);
        assertThat(ctx.lastLon()).isEqualTo(127.0);
        assertThat(ctx.lastOnGround()).isFalse();
        assertThat(ctx.lastSeenStreamMs()).isEqualTo(INGEST_MS);
    }

    // ---- 중복과 늦은 점 ----

    private double counter(String name) {
        return registry.get(name).counter().count();
    }

    private double late(String outcome) {
        return registry.get("processor.late").tag("outcome", outcome).counter().count();
    }

    private AircraftReport pointAt(long eventOffsetMs, long ingestOffsetMs) {
        return base().tsEventMs(EVENT_MS + eventOffsetMs)
                .tsIngestMs(INGEST_MS + ingestOffsetMs)
                .altBaroFt(10000)
                .onGround(false)
                .build();
    }

    @Test
    void 같은_ts_event_ms의_점이_또_오면_출력_없이_중복으로만_센다() {
        send(pointAt(0, 0));
        send(pointAt(0, 5000));

        assertThat(clean.getQueueSize()).isEqualTo(1L);
        assertThat(state.getQueueSize()).isEqualTo(1L);
        assertThat(dlq.isEmpty()).isTrue();
        assertThat(counter("processor.duplicates")).isEqualTo(1.0);
        assertThat(late("clean")).isZero();
    }

    @Test
    void 늦은_점은_late_true인_clean만_나오고_state는_나오지_않는다() {
        send(pointAt(60_000, 60_000));
        send(pointAt(0, 61_000));

        List<AircraftState> cleaned =
                clean.readValuesToList().stream()
                        .map(v -> Json.fromJson(v, AircraftState.class))
                        .toList();
        assertThat(cleaned).hasSize(2);
        assertThat(cleaned.get(0).late()).isFalse();
        assertThat(cleaned.get(1).late()).isTrue();
        assertThat(cleaned.get(1).tsEventMs()).isEqualTo(EVENT_MS);
        assertThat(state.getQueueSize()).isEqualTo(1L);
        assertThat(dlq.isEmpty()).isTrue();
        assertThat(late("clean")).isEqualTo(1.0);
        assertThat(late("too_late")).isZero();
        assertThat(counter("processor.duplicates")).isZero();
    }

    @Test
    void 늦은_점은_track_ctx를_바꾸지_않는다() {
        send(pointAt(60_000, 60_000));
        TrackContext before = TrackContextCodec.deserialize(ctxStore().get("abc123"));

        send(pointAt(0, 61_000));
        TrackContext after = TrackContextCodec.deserialize(ctxStore().get("abc123"));

        assertThat(after).isEqualTo(before);
        assertThat(after.lastTsEventMs()).isEqualTo(EVENT_MS + 60_000);
    }

    @Test
    void 중복은_track_ctx를_바꾸지_않는다() {
        send(pointAt(0, 0));
        TrackContext before = TrackContextCodec.deserialize(ctxStore().get("abc123"));

        send(pointAt(0, 5000));

        assertThat(TrackContextCodec.deserialize(ctxStore().get("abc123"))).isEqualTo(before);
    }

    @Test
    void 차이가_정확히_lateness_max_ms이면_늦은_점으로_처리한다() {
        send(pointAt(600_000, 600_000));
        send(pointAt(0, 601_000));

        assertThat(clean.getQueueSize()).isEqualTo(2L);
        assertThat(state.getQueueSize()).isEqualTo(1L);
        assertThat(dlq.isEmpty()).isTrue();
        assertThat(late("clean")).isEqualTo(1.0);
    }

    @Test
    void 차이가_lateness_max_ms를_1ms_넘으면_TOO_LATE로_dlq에_나온다() {
        send(pointAt(600_000, 600_000));
        send(pointAt(-1, 601_000));

        assertThat(readDlq().reason()).isEqualTo(DlqReason.TOO_LATE);
        assertThat(dropped(DlqReason.TOO_LATE)).isEqualTo(1.0);
        assertThat(clean.getQueueSize()).isEqualTo(1L);
        assertThat(state.getQueueSize()).isEqualTo(1L);
        assertThat(late("clean")).isZero();
        assertThat(late("too_late")).isEqualTo(1.0);
        assertThat(TrackContextCodec.deserialize(ctxStore().get("abc123")).lastTsEventMs())
                .isEqualTo(EVENT_MS + 600_000);
    }

    @Test
    void 항공기마다_순서를_따로_판정한다() {
        send(pointAt(60_000, 60_000));
        send(base().icao24("def456").tsEventMs(EVENT_MS).tsIngestMs(INGEST_MS + 61_000).build());

        assertThat(clean.getQueueSize()).isEqualTo(2L);
        assertThat(state.getQueueSize()).isEqualTo(2L);
        assertThat(late("clean")).isZero();
    }

    // ---- 순간이동 ----

    private AircraftReport nearAt(double lat, long offsetMs) {
        return base().lat(lat)
                .tsEventMs(EVENT_MS + offsetMs)
                .tsIngestMs(INGEST_MS + offsetMs)
                .altBaroFt(10000)
                .onGround(false)
                .build();
    }

    private AircraftReport jumpAt(long offsetMs) {
        return nearAt(41.5, offsetMs);
    }

    private TrackContext ctxOf(String icao24) {
        return TrackContextCodec.deserialize(ctxStore().get(icao24));
    }

    @Test
    void 속도가_한도를_넘는_점은_IMPLIED_SPEED_TOO_HIGH로_dlq에_나오고_clean_state는_나오지_않는다() {
        send(nearAt(37.5, 0));
        send(jumpAt(60_000));

        assertThat(readDlq().reason()).isEqualTo(DlqReason.IMPLIED_SPEED_TOO_HIGH);
        assertThat(dropped(DlqReason.IMPLIED_SPEED_TOO_HIGH)).isEqualTo(1.0);
        assertThat(clean.getQueueSize()).isEqualTo(1L);
        assertThat(state.getQueueSize()).isEqualTo(1L);
    }

    @Test
    void 보류된_점은_ctx의_위치와_시각을_바꾸지_않고_streak와_후보만_저장한다() {
        send(nearAt(37.5, 0));
        send(jumpAt(60_000));

        TrackContext ctx = ctxOf("abc123");

        assertThat(ctx.lastTsEventMs()).isEqualTo(EVENT_MS);
        assertThat(ctx.lastLat()).isEqualTo(37.5);
        assertThat(ctx.teleportStreak()).isEqualTo(1);
        assertThat(ctx.teleportCandidate())
                .isEqualTo(new TrackContext.TeleportCandidate(41.5, 127.0, EVENT_MS + 60_000));
    }

    @Test
    void 튄_점_다음에_정상_점이_오면_통과하고_streak가_0으로_돌아간다() {
        send(nearAt(37.5, 0));
        send(jumpAt(60_000));
        send(nearAt(37.6, 120_000));

        assertThat(clean.getQueueSize()).isEqualTo(2L);
        assertThat(state.getQueueSize()).isEqualTo(2L);
        TrackContext ctx = ctxOf("abc123");
        assertThat(ctx.teleportStreak()).isZero();
        assertThat(ctx.teleportCandidate()).isNull();
        assertThat(ctx.lastLat()).isEqualTo(37.6);
        assertThat(dropped(DlqReason.IMPLIED_SPEED_TOO_HIGH)).isEqualTo(1.0);
    }

    @Test
    void 연속으로_limit회_넘으면_세_번째_점에서_기준점을_재설정하고_POS_RESET이_붙는다() {
        send(nearAt(37.5, 0));
        send(jumpAt(60_000));
        send(jumpAt(120_000));
        send(jumpAt(180_000));

        assertThat(dropped(DlqReason.IMPLIED_SPEED_TOO_HIGH)).isEqualTo(2.0);
        assertThat(dlq.getQueueSize()).isEqualTo(2L);
        assertThat(state.getQueueSize()).isEqualTo(2L);
        readState();
        AircraftState reset = readState();
        assertThat(reset.lat()).isEqualTo(41.5);
        assertThat(reset.flags()).containsExactly(StateFlag.POS_RESET);
        TrackContext ctx = ctxOf("abc123");
        assertThat(ctx.lastLat()).isEqualTo(41.5);
        assertThat(ctx.lastTsEventMs()).isEqualTo(EVENT_MS + 180_000);
        assertThat(ctx.teleportStreak()).isZero();
        assertThat(ctx.teleportCandidate()).isNull();
    }

    @Test
    void 재설정_뒤에는_새_위치가_기준이라_가까운_점은_정상으로_통과한다() {
        send(nearAt(37.5, 0));
        send(jumpAt(60_000));
        send(jumpAt(120_000));
        send(jumpAt(180_000));
        send(nearAt(41.6, 240_000));

        assertThat(dropped(DlqReason.IMPLIED_SPEED_TOO_HIGH)).isEqualTo(2.0);
        assertThat(clean.getQueueSize()).isEqualTo(3L);
        assertThat(ctxOf("abc123").lastLat()).isEqualTo(41.6);
    }

    @Test
    void 시간차가_1초_미만이면_검사하지_않고_통과한다() {
        send(nearAt(37.5, 0));
        send(nearAt(41.5, 500));

        assertThat(dlq.isEmpty()).isTrue();
        assertThat(clean.getQueueSize()).isEqualTo(2L);
        assertThat(ctxOf("abc123").lastLat()).isEqualTo(41.5);
    }

    @Test
    void 늦은_점은_순간이동_검사를_거치지_않는다() {
        send(nearAt(37.5, 60_000));
        send(
                base().lat(41.5)
                        .tsEventMs(EVENT_MS)
                        .tsIngestMs(INGEST_MS + 61_000)
                        .altBaroFt(10000)
                        .onGround(false)
                        .build());

        assertThat(dlq.isEmpty()).isTrue();
        assertThat(clean.getQueueSize()).isEqualTo(2L);
        assertThat(late("clean")).isEqualTo(1.0);
        assertThat(ctxOf("abc123").teleportStreak()).isZero();
    }

    @Test
    void 항공기마다_streak를_따로_센다() {
        send(nearAt(37.5, 0));
        send(jumpAt(60_000));
        send(
                base().icao24("def456")
                        .tsEventMs(EVENT_MS + 61_000)
                        .tsIngestMs(INGEST_MS + 61_000)
                        .altBaroFt(10000)
                        .onGround(false)
                        .build());

        assertThat(ctxOf("abc123").teleportStreak()).isEqualTo(1);
        assertThat(ctxOf("def456").teleportStreak()).isZero();
    }

    // ---- 이륙/착륙 이벤트 ----

    private static final double RKSI_LAT = 37.4602;
    private static final double RKSI_LON = 126.4407;

    private static AirportIndex airports() {
        String csv =
                "ident,type,name,latitude_deg,longitude_deg,scheduled_service\n"
                        + "RKSI,large_airport,Incheon,37.4602,126.4407,yes\n"
                        + "RKPK,large_airport,Gimhae,35.1795,128.9382,yes\n";
        return AirportIndex.fromCsv(new StringReader(csv));
    }

    private AircraftReport movement(
            double lat, double lon, long offsetMs, boolean onGround, String callsign) {
        return base().lat(lat)
                .lon(lon)
                .tsEventMs(EVENT_MS + offsetMs)
                .tsIngestMs(INGEST_MS + offsetMs)
                .altBaroFt(onGround ? 0 : 3000)
                .onGround(onGround)
                .callsign(callsign)
                .build();
    }

    private List<AircraftEvent> readEvents() {
        return events.readValuesToList().stream()
                .map(v -> Json.fromJson(v, AircraftEvent.class))
                .toList();
    }

    private static boolean isGround(EventType type) {
        return type == EventType.TAKEOFF || type == EventType.LANDING;
    }

    private List<AircraftEvent> readGroundEvents() {
        return readEvents().stream().filter(e -> isGround(e.type())).toList();
    }

    private List<TestRecord<String, String>> readGroundRecords() {
        return events.readRecordsToList().stream()
                .filter(r -> isGround(Json.fromJson(r.value(), AircraftEvent.class).type()))
                .toList();
    }

    private double eventCount(EventType type) {
        return registry.get("processor.events").tag("type", type.name()).counter().count();
    }

    @Test
    void 지상에서_공중으로_바뀌면_TAKEOFF가_나오고_이전_위치의_공항이_붙는다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, true, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.01, 30_000, false, "KAL123"));

        List<AircraftEvent> out = readGroundEvents();

        assertThat(out).hasSize(1);
        AircraftEvent event = out.get(0);
        assertThat(event.type()).isEqualTo(EventType.TAKEOFF);
        assertThat(event.icao24()).isEqualTo("abc123");
        assertThat(event.airportIcao()).isEqualTo("RKSI");
        assertThat((Double) event.details().get("airport_match_km")).isEqualTo(0.0);
    }

    @Test
    void 공중에서_지상으로_바뀌면_LANDING이_나오고_현재_위치의_공항이_붙는다() {
        send(movement(RKSI_LAT, RKSI_LON + 0.02, 0, false, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON, 30_000, true, "KAL123"));

        List<AircraftEvent> out = readGroundEvents();

        assertThat(out).hasSize(1);
        AircraftEvent event = out.get(0);
        assertThat(event.type()).isEqualTo(EventType.LANDING);
        assertThat(event.airportIcao()).isEqualTo("RKSI");
        assertThat((Double) event.details().get("airport_match_km")).isEqualTo(0.0);
    }

    @Test
    void 근처에_공항이_없으면_이벤트는_나오지만_airport_icao와_details가_비어_있다() {
        send(movement(36.0, 127.0, 0, true, "KAL123"));
        send(movement(36.0, 127.01, 30_000, false, "KAL123"));

        List<AircraftEvent> out = readGroundEvents();

        assertThat(out).hasSize(1);
        assertThat(out.get(0).type()).isEqualTo(EventType.TAKEOFF);
        assertThat(out.get(0).airportIcao()).isNull();
        assertThat(out.get(0).details()).isNull();
    }

    @Test
    void 이벤트의_키_시각_위치는_현재_점의_값이다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, true, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.01, 30_000, false, "KAL123"));

        TestRecord<String, String> record = readGroundRecords().get(0);
        AircraftEvent event = Json.fromJson(record.value(), AircraftEvent.class);

        assertThat(record.key()).isEqualTo("abc123");
        assertThat(event.tsEventMs()).isEqualTo(EVENT_MS + 30_000);
        assertThat(event.lat()).isEqualTo(RKSI_LAT);
        assertThat(event.lon()).isEqualTo(RKSI_LON + 0.01);
        assertThat(event.eventId()).isEqualTo("TAKEOFF:abc123:" + (EVENT_MS + 30_000));
    }

    @Test
    void 첫_점은_이전_상태가_없어_이벤트가_없다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, false, "KAL123"));

        assertThat(readGroundEvents()).isEmpty();
    }

    @Test
    void on_ground가_그대로면_이벤트가_없다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, true, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.001, 30_000, true, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.1, 60_000, false, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.2, 90_000, false, "KAL123"));

        assertThat(readGroundEvents()).hasSize(1);
    }

    @Test
    void on_ground를_알_수_없는_점은_전환으로_보지_않고_직전_상태를_유지한다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, true, "KAL123"));
        send(
                base().lat(RKSI_LAT)
                        .lon(RKSI_LON + 0.001)
                        .tsEventMs(EVENT_MS + 30_000)
                        .tsIngestMs(INGEST_MS + 30_000)
                        .build());
        assertThat(readGroundEvents()).isEmpty();

        send(movement(RKSI_LAT, RKSI_LON + 0.01, 60_000, false, "KAL123"));

        List<AircraftEvent> out = readGroundEvents();
        assertThat(out).hasSize(1);
        assertThat(out.get(0).type()).isEqualTo(EventType.TAKEOFF);
    }

    @Test
    void 이벤트의_callsign은_보관된_값으로_채워진다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, true, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.01, 30_000, false, null));

        List<AircraftEvent> out = readGroundEvents();

        assertThat(out).hasSize(1);
        assertThat(out.get(0).callsign()).isEqualTo("KAL123");
    }

    @Test
    void 이벤트에도_emit_wall_ms와_schema_version_헤더만_복사된다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, true, "KAL123"));
        Headers headers = new RecordHeaders();
        headers.add("emit_wall_ms", "1700000000500".getBytes(StandardCharsets.UTF_8));
        headers.add("schema_version", "1".getBytes(StandardCharsets.UTF_8));
        headers.add("trace", "x".getBytes(StandardCharsets.UTF_8));
        AircraftReport report = movement(RKSI_LAT, RKSI_LON + 0.01, 30_000, false, "KAL123");

        raw.pipeInput(
                new TestRecord<>(
                        report.icao24(),
                        Json.toJson(report),
                        headers,
                        Instant.ofEpochMilli(INGEST_MS + 30_000)));

        TestRecord<String, String> out = readGroundRecords().get(0);
        assertThat(
                        new String(
                                out.getHeaders().lastHeader("emit_wall_ms").value(),
                                StandardCharsets.UTF_8))
                .isEqualTo("1700000000500");
        assertThat(
                        new String(
                                out.getHeaders().lastHeader("schema_version").value(),
                                StandardCharsets.UTF_8))
                .isEqualTo("1");
        assertThat(out.getHeaders().lastHeader("trace")).isNull();
    }

    @Test
    void 중복_점은_이벤트를_다시_내지_않는다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, true, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.01, 30_000, false, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.01, 30_000, false, "KAL123"));

        assertThat(readGroundEvents()).hasSize(1);
    }

    @Test
    void 늦은_점은_이벤트를_내지_않고_상태도_바꾸지_않는다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, true, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.02, 60_000, false, "KAL123"));
        events.readValuesToList();

        send(movement(RKSI_LAT, RKSI_LON + 0.01, 30_000, true, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.03, 90_000, false, "KAL123"));

        assertThat(readGroundEvents()).isEmpty();
    }

    @Test
    void 순간이동으로_보류된_점은_이벤트를_내지_않는다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, true, "KAL123"));
        send(movement(41.5, RKSI_LON, 30_000, false, "KAL123"));

        assertThat(readGroundEvents()).isEmpty();
    }

    @Test
    void 이벤트를_내면_type별_지표가_늘어난다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, true, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.01, 30_000, false, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON, 60_000, true, "KAL123"));

        assertThat(eventCount(EventType.TAKEOFF)).isEqualTo(1);
        assertThat(eventCount(EventType.LANDING)).isEqualTo(1);
        assertThat(eventCount(EventType.AIRPORT_ENTER)).isEqualTo(1);
        assertThat(eventCount(EventType.AIRPORT_EXIT)).isZero();
    }

    @Test
    void 이벤트가_나가도_clean과_state는_그대로_나온다() {
        send(movement(RKSI_LAT, RKSI_LON, 0, true, "KAL123"));
        send(movement(RKSI_LAT, RKSI_LON + 0.01, 30_000, false, "KAL123"));

        assertThat(clean.readValuesToList()).hasSize(2);
        assertThat(state.readValuesToList()).hasSize(2);
        assertThat(readGroundEvents()).hasSize(1);
    }

    // ---- 공항 구역, 비상 squawk, 급강하 이벤트 ----

    private static double lat(double degreesNorthOfRksi) {
        return RKSI_LAT + degreesNorthOfRksi;
    }

    private AircraftReport flight(
            double lat, long offsetMs, Integer altFt, Integer vrateFpm, String squawk) {
        return base().lat(lat)
                .lon(RKSI_LON)
                .tsEventMs(EVENT_MS + offsetMs)
                .tsIngestMs(INGEST_MS + offsetMs)
                .altBaroFt(altFt)
                .vrateFpm(vrateFpm)
                .squawk(squawk)
                .onGround(false)
                .build();
    }

    private List<AircraftEvent> only(List<AircraftEvent> all, EventType type) {
        return all.stream().filter(e -> e.type() == type).toList();
    }

    @Test
    void 구역_밖에서_안으로_들어오면_AIRPORT_ENTER가_나온다() {
        send(flight(lat(0.3), 0, 5000, 0, "1200"));
        send(flight(lat(0.1), 120_000, 3000, 0, "1200"));

        List<AircraftEvent> enters = only(readEvents(), EventType.AIRPORT_ENTER);

        assertThat(enters).hasSize(1);
        AircraftEvent event = enters.get(0);
        assertThat(event.airportIcao()).isEqualTo("RKSI");
        assertThat(event.tsEventMs()).isEqualTo(EVENT_MS + 120_000);
        assertThat(event.lat()).isEqualTo(lat(0.1));
        assertThat((Double) event.details().get("distance_km")).isBetween(11.0, 11.3);
    }

    @Test
    void 첫_점이_구역_안이면_바로_진입으로_본다() {
        send(flight(lat(0.05), 0, 3000, 0, "1200"));

        assertThat(only(readEvents(), EventType.AIRPORT_ENTER)).hasSize(1);
    }

    @Test
    void 고도가_높으면_구역_안이어도_진입이_아니고_내려오면_진입한다() {
        send(flight(lat(0.1), 0, 20000, 0, "1200"));
        assertThat(only(readEvents(), EventType.AIRPORT_ENTER)).isEmpty();

        send(flight(lat(0.1), 120_000, 8000, 0, "1200"));
        assertThat(only(readEvents(), EventType.AIRPORT_ENTER)).hasSize(1);
    }

    @Test
    void 구역_안에서_enter_km와_exit_km_사이로_나가도_이탈이_아니다() {
        send(flight(lat(0.1), 0, 3000, 0, "1200"));
        send(flight(lat(0.15), 120_000, 3000, 0, "1200"));

        List<AircraftEvent> all = readEvents();

        assertThat(only(all, EventType.AIRPORT_ENTER)).hasSize(1);
        assertThat(only(all, EventType.AIRPORT_EXIT)).isEmpty();
    }

    @Test
    void exit_km를_넘으면_AIRPORT_EXIT가_나오고_거리가_붙는다() {
        send(flight(lat(0.1), 0, 3000, 0, "1200"));
        send(flight(lat(0.2), 120_000, 3000, 0, "1200"));

        List<AircraftEvent> exits = only(readEvents(), EventType.AIRPORT_EXIT);

        assertThat(exits).hasSize(1);
        assertThat(exits.get(0).airportIcao()).isEqualTo("RKSI");
        assertThat(exits.get(0).tsEventMs()).isEqualTo(EVENT_MS + 120_000);
        assertThat((Double) exits.get(0).details().get("distance_km")).isBetween(22.0, 22.5);
    }

    @Test
    void 이탈한_뒤_다시_들어오면_진입이_다시_나온다() {
        send(flight(lat(0.1), 0, 3000, 0, "1200"));
        send(flight(lat(0.2), 120_000, 3000, 0, "1200"));
        send(flight(lat(0.1), 240_000, 3000, 0, "1200"));

        List<AircraftEvent> all = readEvents();

        assertThat(only(all, EventType.AIRPORT_ENTER)).hasSize(2);
        assertThat(only(all, EventType.AIRPORT_EXIT)).hasSize(1);
    }

    @Test
    void 진입한_공항은_ctx에_기록되고_이탈하면_지워진다() {
        send(flight(lat(0.1), 0, 3000, 0, "1200"));
        assertThat(ctxOf("abc123").inAirportIcao()).isEqualTo("RKSI");

        send(flight(lat(0.2), 120_000, 3000, 0, "1200"));
        assertThat(ctxOf("abc123").inAirportIcao()).isNull();
    }

    @Test
    void 늦은_점은_구역_상태를_바꾸지_않는다() {
        send(flight(lat(0.1), 0, 3000, 0, "1200"));
        send(flight(lat(0.12), 120_000, 3000, 0, "1200"));
        events.readValuesToList();

        send(flight(lat(0.3), 60_000, 3000, 0, "1200"));

        assertThat(only(readEvents(), EventType.AIRPORT_EXIT)).isEmpty();
        assertThat(ctxOf("abc123").inAirportIcao()).isEqualTo("RKSI");
    }

    @Test
    void 순간이동으로_보류된_점은_구역_상태를_바꾸지_않는다() {
        send(flight(lat(0.1), 0, 3000, 0, "1200"));
        events.readValuesToList();

        send(flight(41.5, 30_000, 3000, 0, "1200"));

        assertThat(readEvents()).isEmpty();
        assertThat(ctxOf("abc123").inAirportIcao()).isEqualTo("RKSI");
    }

    @Test
    void squawk가_비상_코드로_바뀌면_EMERGENCY_SQUAWK가_나온다() {
        send(flight(lat(0.3), 0, 30000, 0, "1200"));
        send(flight(lat(0.3), 60_000, 30000, 0, "7700"));

        List<AircraftEvent> out = only(readEvents(), EventType.EMERGENCY_SQUAWK);

        assertThat(out).hasSize(1);
        assertThat(out.get(0).details()).containsEntry("squawk", "7700");
        assertThat(out.get(0).tsEventMs()).isEqualTo(EVENT_MS + 60_000);
        assertThat(out.get(0).eventId())
                .isEqualTo("EMERGENCY_SQUAWK:abc123:" + (EVENT_MS + 60_000));
    }

    @Test
    void 첫_점부터_비상_squawk이면_바로_나온다() {
        send(flight(lat(0.3), 0, 30000, 0, "7500"));

        assertThat(only(readEvents(), EventType.EMERGENCY_SQUAWK)).hasSize(1);
    }

    @Test
    void 비상_squawk가_이어지는_동안_반복하지_않는다() {
        send(flight(lat(0.3), 0, 30000, 0, "1200"));
        send(flight(lat(0.3), 60_000, 30000, 0, "7700"));
        send(flight(lat(0.3), 120_000, 30000, 0, "7700"));

        assertThat(only(readEvents(), EventType.EMERGENCY_SQUAWK)).hasSize(1);
    }

    @Test
    void squawk가_빠진_점은_직전_값을_유지해_다시_나오지_않는다() {
        send(flight(lat(0.3), 0, 30000, 0, "1200"));
        send(flight(lat(0.3), 60_000, 30000, 0, "7700"));
        send(flight(lat(0.3), 120_000, 30000, 0, null));
        send(flight(lat(0.3), 180_000, 30000, 0, "7700"));

        assertThat(only(readEvents(), EventType.EMERGENCY_SQUAWK)).hasSize(1);
        assertThat(ctxOf("abc123").squawk()).isEqualTo("7700");
    }

    @Test
    void 다른_비상_코드로_바뀌면_다시_나온다() {
        send(flight(lat(0.3), 0, 30000, 0, "7600"));
        send(flight(lat(0.3), 60_000, 30000, 0, "7700"));

        assertThat(only(readEvents(), EventType.EMERGENCY_SQUAWK)).hasSize(2);
    }

    @Test
    void 늦은_점의_squawk는_무시한다() {
        send(flight(lat(0.3), 0, 30000, 0, "1200"));
        send(flight(lat(0.3), 120_000, 30000, 0, "1200"));
        events.readValuesToList();

        send(flight(lat(0.3), 60_000, 30000, 0, "7700"));

        assertThat(readEvents()).isEmpty();
        assertThat(ctxOf("abc123").squawk()).isEqualTo("1200");
    }

    @Test
    void 하강률이_기준_이하이면_RAPID_DESCENT가_한_번_나온다() {
        send(flight(lat(0.3), 0, 8000, -1000, "1200"));
        send(flight(lat(0.3), 60_000, 7000, -6400, "1200"));
        send(flight(lat(0.3), 120_000, 6000, -7000, "1200"));

        List<AircraftEvent> out = only(readEvents(), EventType.RAPID_DESCENT);

        assertThat(out).hasSize(1);
        assertThat(out.get(0).details()).containsEntry("vrate_fpm", -6400);
        assertThat(out.get(0).tsEventMs()).isEqualTo(EVENT_MS + 60_000);
        assertThat(ctxOf("abc123").rapidDescentActive()).isTrue();
    }

    @Test
    void 하강률이_회복_기준보다_약해지면_끝나고_다시_빠르면_다시_나온다() {
        send(flight(lat(0.3), 0, 9000, -6400, "1200"));
        send(flight(lat(0.3), 60_000, 8000, -3000, "1200"));
        assertThat(ctxOf("abc123").rapidDescentActive()).isTrue();

        send(flight(lat(0.3), 120_000, 7500, -2000, "1200"));
        assertThat(ctxOf("abc123").rapidDescentActive()).isFalse();

        send(flight(lat(0.3), 180_000, 7000, -6500, "1200"));

        assertThat(only(readEvents(), EventType.RAPID_DESCENT)).hasSize(2);
    }

    @Test
    void 고도가_기준_이하이면_급강하로_보지_않는다() {
        send(flight(lat(0.3), 0, 1500, -7000, "1200"));

        assertThat(only(readEvents(), EventType.RAPID_DESCENT)).isEmpty();
    }

    @Test
    void 한_점에서_여러_이벤트가_나면_순서대로_나온다() {
        send(flight(lat(0.3), 0, 9000, -1000, "1200"));
        send(flight(lat(0.1), 120_000, 8000, -7000, "7700"));

        List<EventType> types = readEvents().stream().map(AircraftEvent::type).toList();

        assertThat(types)
                .containsExactly(
                        EventType.AIRPORT_ENTER,
                        EventType.EMERGENCY_SQUAWK,
                        EventType.RAPID_DESCENT);
    }

    @Test
    void 새_이벤트도_type별_지표가_늘어난다() {
        send(flight(lat(0.3), 0, 9000, -1000, "1200"));
        send(flight(lat(0.1), 120_000, 8000, -7000, "7700"));
        send(flight(lat(0.2), 240_000, 8000, -7000, "7700"));

        assertThat(eventCount(EventType.AIRPORT_ENTER)).isEqualTo(1);
        assertThat(eventCount(EventType.AIRPORT_EXIT)).isEqualTo(1);
        assertThat(eventCount(EventType.EMERGENCY_SQUAWK)).isEqualTo(1);
        assertThat(eventCount(EventType.RAPID_DESCENT)).isEqualTo(1);
    }

    // ---- 실패 경로 ----

    @Test
    void 읽을_수_없는_값은_PARSE_ERROR로_dlq에_나오고_원본이_남는다() {
        raw.pipeInput("abc123", "not json");

        DlqEnvelope envelope = readDlq();

        assertThat(envelope.reason()).isEqualTo(DlqReason.PARSE_ERROR);
        assertThat(envelope.sourceTopic()).isEqualTo(Topics.RAW);
        assertThat(envelope.originalValue()).isEqualTo("not json");
        assertThat(clean.isEmpty()).isTrue();
        assertThat(state.isEmpty()).isTrue();
    }

    @Test
    void 필수_필드가_빠진_JSON도_PARSE_ERROR다() {
        raw.pipeInput("abc123", "{\"icao24\":\"abc123\"}");

        assertThat(readDlq().reason()).isEqualTo(DlqReason.PARSE_ERROR);
        assertThat(state.isEmpty()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
        "ABC123, 37.5, 127.0, -1000, INVALID_ICAO24",
        "abc123, 91.0, 127.0, -1000, LAT_LON_RANGE",
        "abc123, 37.5, 181.0, -1000, LAT_LON_RANGE",
        "abc123, 0.0, 0.0, -1000, NULL_ISLAND",
        "abc123, 37.5, 127.0, 5001, FUTURE_TIMESTAMP",
    })
    void 검증에_실패한_점은_사유별로_dlq에_나오고_ctx를_만들지_않는다(
            String icao24, double lat, double lon, long eventOffsetMs, DlqReason expected) {
        send(base().icao24(icao24).lat(lat).lon(lon).tsEventMs(INGEST_MS + eventOffsetMs).build());

        assertThat(readDlq().reason()).isEqualTo(expected);
        assertThat(clean.isEmpty()).isTrue();
        assertThat(state.isEmpty()).isTrue();
        KeyValueStore<String, byte[]> store =
                driver.getKeyValueStore(TopologyConfig.STORE_TRACK_CTX);
        assertThat(store.get(icao24)).isNull();
    }

    @Test
    void dlq_레코드는_키가_없고_헤더가_복사된다() {
        Headers headers = new RecordHeaders();
        headers.add("emit_wall_ms", "1700000000500".getBytes(StandardCharsets.UTF_8));

        raw.pipeInput(
                new TestRecord<>("abc123", "not json", headers, Instant.ofEpochMilli(INGEST_MS)));

        TestRecord<String, String> out = dlq.readRecord();
        assertThat(out.getKey()).isNull();
        assertThat(out.getHeaders().lastHeader("emit_wall_ms")).isNotNull();
    }

    @Test
    void track_ctx_값을_읽을_수_없으면_INTERNAL_ERROR로_dlq에_나오고_저장_값은_그대로다() {
        KeyValueStore<String, byte[]> store =
                driver.getKeyValueStore(TopologyConfig.STORE_TRACK_CTX);
        byte[] garbage = "garbage".getBytes(StandardCharsets.UTF_8);
        store.put("abc123", garbage);
        AircraftReport report = base().altBaroFt(10000).onGround(false).build();

        send(report);

        DlqEnvelope envelope = readDlq();
        assertThat(envelope.reason()).isEqualTo(DlqReason.INTERNAL_ERROR);
        assertThat(envelope.originalValue()).isEqualTo(Json.toJson(report));
        assertThat(clean.isEmpty()).isTrue();
        assertThat(state.isEmpty()).isTrue();
        assertThat(store.get("abc123")).isEqualTo(garbage);
        assertThat(dropped(DlqReason.INTERNAL_ERROR)).isEqualTo(1.0);
    }

    @Test
    void 한_항공기의_ctx가_깨져도_다른_항공기는_계속_처리한다() {
        KeyValueStore<String, byte[]> store =
                driver.getKeyValueStore(TopologyConfig.STORE_TRACK_CTX);
        store.put("abc123", "garbage".getBytes(StandardCharsets.UTF_8));

        send(base().icao24("abc123").altBaroFt(10000).onGround(false).build());
        send(base().icao24("def456").altBaroFt(10000).onGround(false).build());

        assertThat(readDlq().reason()).isEqualTo(DlqReason.INTERNAL_ERROR);
        assertThat(readState().icao24()).isEqualTo("def456");
        assertThat(state.isEmpty()).isTrue();
    }

    @Test
    void 검증에_실패한_점의_dlq_detail에_실패한_값이_들어간다() {
        send(base().lat(123.4).lon(127.0).tsEventMs(INGEST_MS - 1000).build());

        DlqEnvelope envelope = readDlq();
        assertThat(envelope.reason()).isEqualTo(DlqReason.LAT_LON_RANGE);
        assertThat(envelope.detail()).isEqualTo("lat=123.4 lon=127.0");
    }

    @Test
    void 새_점이_반영되면_tombstone과_SIGNAL_LOST_발행_플래그가_해제된다() {
        send(base().build());
        KeyValueStore<String, byte[]> store =
                driver.getKeyValueStore(TopologyConfig.STORE_TRACK_CTX);
        TrackContext flagged =
                TrackContextCodec.deserialize(store.get("abc123")).toBuilder()
                        .signalLostEmitted(true)
                        .tombstoneEmitted(true)
                        .build();
        store.put("abc123", TrackContextCodec.serialize(flagged));

        send(base().tsEventMs(EVENT_MS + 1000).tsIngestMs(INGEST_MS + 1000).build());

        TrackContext ctx = TrackContextCodec.deserialize(store.get("abc123"));
        assertThat(ctx.signalLostEmitted()).isFalse();
        assertThat(ctx.tombstoneEmitted()).isFalse();
    }

    // ---- 지표 ----

    @Test
    void 입력과_제외_건수가_지표에_기록된다() {
        send(base().altBaroFt(10000).onGround(false).build());
        raw.pipeInput("abc123", "not json");
        send(base().lat(91.0).build());

        assertThat(registry.get("processor.records.in").counter().count()).isEqualTo(3.0);
        assertThat(dropped(DlqReason.PARSE_ERROR)).isEqualTo(1.0);
        assertThat(dropped(DlqReason.LAT_LON_RANGE)).isEqualTo(1.0);
        assertThat(dropped(DlqReason.NULL_ISLAND)).isZero();
    }

    // ---- 주기작업 ----
    @Test
    void 다른_키가_10분_뒤에_들어오면_앞선_키의_tombstone이_state에만_나간다() {
        send(at("aaaaaa", INGEST_MS));
        send(at("bbbbbb", INGEST_MS + 10 * MIN_MS));

        assertThat(tombstonesOf("aaaaaa")).hasSize(1);
        assertThat(clean.readRecordsToList()).noneMatch(r -> r.getValue() == null);
    }

    @Test
    void 마지막_수신_후_10분이_안_되면_tombstone이_나가지_않는다() {
        send(at("aaaaaa", INGEST_MS));
        send(at("bbbbbb", INGEST_MS + 10 * MIN_MS - 1));

        assertThat(tombstonesOf("aaaaaa")).isEmpty();
    }

    @Test
    void tombstone은_같은_키에_한_번만_나간다() {
        send(at("aaaaaa", INGEST_MS));
        send(at("bbbbbb", INGEST_MS + 10 * MIN_MS));
        send(at("bbbbbb", INGEST_MS + 12 * MIN_MS));
        send(at("bbbbbb", INGEST_MS + 14 * MIN_MS));

        assertThat(tombstonesOf("aaaaaa")).hasSize(1);
    }

    @Test
    void tombstone_뒤에_다시_나타났다가_다시_사라지면_한_번_더_나간다() {
        send(at("aaaaaa", INGEST_MS));
        send(at("bbbbbb", INGEST_MS + 10 * MIN_MS));
        send(at("aaaaaa", INGEST_MS + 11 * MIN_MS));
        send(at("bbbbbb", INGEST_MS + 22 * MIN_MS));

        assertThat(tombstonesOf("aaaaaa")).hasSize(2);
    }

    @Test
    void tombstone을_낸_키는_30분이_지나면_추가_발행_없이_ctx만_지워진다() {
        send(at("aaaaaa", INGEST_MS));
        send(at("bbbbbb", INGEST_MS + 10 * MIN_MS));
        assertThat(ctxStore().get("aaaaaa")).isNotNull();

        send(at("cccccc", INGEST_MS + 30 * MIN_MS));

        assertThat(ctxStore().get("aaaaaa")).isNull();
        assertThat(tombstonesOf("aaaaaa")).hasSize(1);
    }

    @Test
    void 삭제_기준을_넘겨서_들어온_경우_tombstone을_내고_ctx를_지운다() {
        send(at("aaaaaa", INGEST_MS));
        send(at("bbbbbb", INGEST_MS + 30 * MIN_MS));

        assertThat(tombstonesOf("aaaaaa")).hasSize(1);
        assertThat(ctxStore().get("aaaaaa")).isNull();
        assertThat(ctxStore().get("bbbbbb")).isNotNull();
    }

    @Test
    void 삭제된_뒤_다시_나타나면_새로_시작한다() {
        send(at("aaaaaa", INGEST_MS));
        send(at("bbbbbb", INGEST_MS + 30 * MIN_MS));
        send(at("aaaaaa", INGEST_MS + 31 * MIN_MS));

        TrackContext ctx = TrackContextCodec.deserialize(ctxStore().get("aaaaaa"));
        assertThat(ctx.firstSeenMs()).isEqualTo(INGEST_MS + 31 * MIN_MS - 1000);
        assertThat(ctx.tombstoneEmitted()).isFalse();
    }

    @Test
    void tombstone을_낼_때_편명과_등록기호_보관_값을_비운다() {
        send(at("aaaaaa", INGEST_MS));
        TrackContext withCallsign =
                TrackContextCodec.deserialize(ctxStore().get("aaaaaa")).toBuilder()
                        .lastCallsign("KAL123")
                        .lastCallsignTsMs(INGEST_MS)
                        .lastRegistration("HL1234")
                        .build();
        ctxStore().put("aaaaaa", TrackContextCodec.serialize(withCallsign));

        send(at("bbbbbb", INGEST_MS + 10 * MIN_MS));

        TrackContext ctx = TrackContextCodec.deserialize(ctxStore().get("aaaaaa"));
        assertThat(ctx.tombstoneEmitted()).isTrue();
        assertThat(ctx.lastCallsign()).isNull();
        assertThat(ctx.lastCallsignTsMs()).isNull();
        assertThat(ctx.lastRegistration()).isNull();
    }

    @Test
    void tombstone은_schema_version_헤더만_갖고_시각은_스트림_시간이다() {
        send(at("aaaaaa", INGEST_MS));
        send(at("bbbbbb", INGEST_MS + 10 * MIN_MS));

        TestRecord<String, String> tombstone = tombstonesOf("aaaaaa").get(0);
        assertThat(tombstone.getHeaders().toArray()).hasSize(1);
        assertThat(
                        new String(
                                tombstone.getHeaders().lastHeader("schema_version").value(),
                                StandardCharsets.UTF_8))
                .isEqualTo("1");
        assertThat(tombstone.getHeaders().lastHeader("emit_wall_ms")).isNull();
        assertThat(tombstone.getRecordTime().toEpochMilli()).isEqualTo(INGEST_MS + 10 * MIN_MS);
    }

    @Test
    void 읽을_수_없는_ctx는_건너뛰고_나머지는_정리한다() {
        send(at("aaaaaa", INGEST_MS));
        ctxStore().put("zzzzzz", "not json".getBytes(StandardCharsets.UTF_8));

        send(at("bbbbbb", INGEST_MS + 10 * MIN_MS));

        assertThat(tombstonesOf("aaaaaa")).hasSize(1);
        assertThat(ctxStore().get("zzzzzz")).isNotNull();
    }

    @Test
    void tombstone을_내면_지표가_늘고_store_크기는_남은_키_수가_된다() {
        send(at("aaaaaa", INGEST_MS));
        send(at("bbbbbb", INGEST_MS + 10 * MIN_MS));

        assertThat(registry.get("processor.tombstones").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("processor.store.size").gauge().value()).isEqualTo(2.0);

        send(at("cccccc", INGEST_MS + 30 * MIN_MS));

        assertThat(registry.get("processor.tombstones").counter().count()).isEqualTo(2.0);
        assertThat(registry.get("processor.store.size").gauge().value()).isEqualTo(2.0);
    }

    // ---- SIGNAL_LOST ----

    private AircraftReport airborne(
            String icao24, long ingestMs, String callsign, double lat, double lon, int altFt) {
        return base().icao24(icao24)
                .callsign(callsign)
                .lat(lat)
                .lon(lon)
                .tsEventMs(ingestMs - 1000)
                .tsIngestMs(ingestMs)
                .altBaroFt(altFt)
                .onGround(false)
                .build();
    }

    private AircraftReport airborne(String icao24, long ingestMs, String callsign) {
        return airborne(icao24, ingestMs, callsign, 36.0, 127.0, 30000);
    }

    private AircraftReport onGroundAt(String icao24, long ingestMs) {
        return base().icao24(icao24)
                .lat(36.0)
                .lon(127.0)
                .tsEventMs(ingestMs - 1000)
                .tsIngestMs(ingestMs)
                .altBaroFt(0)
                .onGround(true)
                .build();
    }

    private List<AircraftEvent> signalLostOf(String icao24) {
        return readEvents().stream()
                .filter(e -> e.type() == EventType.SIGNAL_LOST && icao24.equals(e.icao24()))
                .toList();
    }

    @Test
    void 비행_중_항공기가_5분_동안_들어오지_않으면_SIGNAL_LOST가_나온다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 5 * MIN_MS, null));

        List<AircraftEvent> lost = signalLostOf("aaaaaa");

        assertThat(lost).hasSize(1);
        AircraftEvent event = lost.get(0);
        assertThat(event.callsign()).isEqualTo("KAL123");
        assertThat(event.tsEventMs()).isEqualTo(INGEST_MS - 1000);
        assertThat(event.lat()).isEqualTo(36.0);
        assertThat(event.lon()).isEqualTo(127.0);
        assertThat(event.airportIcao()).isNull();
        assertThat(event.details()).containsEntry("last_seen_ms", INGEST_MS - 1000);
        assertThat(event.eventId()).isEqualTo("SIGNAL_LOST:aaaaaa:" + (INGEST_MS - 1000));
    }

    @Test
    void 기준보다_1ms_일찍이면_SIGNAL_LOST가_나오지_않는다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 5 * MIN_MS - 1, null));

        assertThat(signalLostOf("aaaaaa")).isEmpty();
    }

    @Test
    void SIGNAL_LOST는_같은_신호_끊김에서_한_번만_나온다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 5 * MIN_MS, null));
        send(airborne("bbbbbb", INGEST_MS + 6 * MIN_MS, null));
        send(airborne("bbbbbb", INGEST_MS + 7 * MIN_MS, null));

        assertThat(signalLostOf("aaaaaa")).hasSize(1);
    }

    @Test
    void 지상에_있던_항공기는_SIGNAL_LOST_없이_tombstone만_나간다() {
        send(onGroundAt("aaaaaa", INGEST_MS));
        send(airborne("bbbbbb", INGEST_MS + 10 * MIN_MS, null));

        assertThat(signalLostOf("aaaaaa")).isEmpty();
        assertThat(tombstonesOf("aaaaaa")).hasSize(1);
    }

    @Test
    void 지상_여부를_모르는_항공기는_SIGNAL_LOST를_내지_않는다() {
        send(at("aaaaaa", INGEST_MS));
        send(airborne("bbbbbb", INGEST_MS + 10 * MIN_MS, null));

        assertThat(signalLostOf("aaaaaa")).isEmpty();
    }

    @Test
    void 신호가_돌아온_뒤_다시_끊기면_SIGNAL_LOST가_다시_나온다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 5 * MIN_MS, null));
        send(airborne("aaaaaa", INGEST_MS + 6 * MIN_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 11 * MIN_MS, null));

        List<AircraftEvent> lost = signalLostOf("aaaaaa");

        assertThat(lost).hasSize(2);
        assertThat(lost.get(0).tsEventMs()).isEqualTo(INGEST_MS - 1000);
        assertThat(lost.get(1).tsEventMs()).isEqualTo(INGEST_MS + 6 * MIN_MS - 1000);
    }

    @Test
    void 발행하면_ctx에_기록되고_새_점이_오면_다시_해제된다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 5 * MIN_MS, null));
        assertThat(ctxOf("aaaaaa").signalLostEmitted()).isTrue();

        send(airborne("aaaaaa", INGEST_MS + 6 * MIN_MS, "KAL123"));
        assertThat(ctxOf("aaaaaa").signalLostEmitted()).isFalse();
    }

    @Test
    void 편명은_보관_한도_안이면_이벤트에_들어간다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("aaaaaa", INGEST_MS + 4 * MIN_MS, null));
        send(airborne("bbbbbb", INGEST_MS + 9 * MIN_MS, null));

        List<AircraftEvent> lost = signalLostOf("aaaaaa");

        assertThat(lost).hasSize(1);
        assertThat(lost.get(0).callsign()).isEqualTo("KAL123");
    }

    @Test
    void 편명은_보관_한도를_넘으면_이벤트에_들어가지_않는다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("aaaaaa", INGEST_MS + 4 * MIN_MS, null));
        send(airborne("aaaaaa", INGEST_MS + 8 * MIN_MS, null));
        send(airborne("aaaaaa", INGEST_MS + 12 * MIN_MS, null));
        send(airborne("bbbbbb", INGEST_MS + 17 * MIN_MS, null));

        List<AircraftEvent> lost = signalLostOf("aaaaaa");

        assertThat(lost).hasSize(1);
        assertThat(lost.get(0).callsign()).isNull();
    }

    @Test
    void 구역_안에서_끊기면_airport_icao가_들어간다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123", lat(0.1), RKSI_LON, 8000));
        send(airborne("bbbbbb", INGEST_MS + 5 * MIN_MS, null));

        List<AircraftEvent> lost = signalLostOf("aaaaaa");

        assertThat(lost).hasSize(1);
        assertThat(lost.get(0).airportIcao()).isEqualTo("RKSI");
    }

    @Test
    void 신호끊김과_tombstone_기준을_한꺼번에_넘기면_둘_다_나가고_편명은_tombstone_전에_읽는다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 10 * MIN_MS, null));

        List<AircraftEvent> lost = signalLostOf("aaaaaa");

        assertThat(lost).hasSize(1);
        assertThat(lost.get(0).callsign()).isEqualTo("KAL123");
        assertThat(tombstonesOf("aaaaaa")).hasSize(1);
        TrackContext ctx = ctxOf("aaaaaa");
        assertThat(ctx.signalLostEmitted()).isTrue();
        assertThat(ctx.tombstoneEmitted()).isTrue();
        assertThat(ctx.lastCallsign()).isNull();
    }

    @Test
    void 삭제_기준까지_한꺼번에_넘기면_SIGNAL_LOST와_tombstone을_내고_ctx를_지운다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 30 * MIN_MS, null));

        assertThat(signalLostOf("aaaaaa")).hasSize(1);
        assertThat(tombstonesOf("aaaaaa")).hasSize(1);
        assertThat(ctxStore().get("aaaaaa")).isNull();
    }

    @Test
    void SIGNAL_LOST_레코드는_키가_icao24이고_schema_version_헤더만_갖고_시각은_스트림_시간이다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 5 * MIN_MS, null));

        TestRecord<String, String> record =
                events.readRecordsToList().stream()
                        .filter(r ->
                                Json.fromJson(r.value(), AircraftEvent.class).type()
                                        == EventType.SIGNAL_LOST)
                        .findFirst()
                        .orElseThrow();

        assertThat(record.key()).isEqualTo("aaaaaa");
        assertThat(record.getHeaders().toArray()).hasSize(1);
        assertThat(
                        new String(
                                record.getHeaders().lastHeader("schema_version").value(),
                                StandardCharsets.UTF_8))
                .isEqualTo("1");
        assertThat(record.getRecordTime().toEpochMilli()).isEqualTo(INGEST_MS + 5 * MIN_MS);
    }

    @Test
    void SIGNAL_LOST를_내면_type별_지표가_늘어난다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 5 * MIN_MS, null));

        assertThat(eventCount(EventType.SIGNAL_LOST)).isEqualTo(1);
    }

    // ---- ts_ingest_ms 가드 ----

    @Test
    void 도착_시각_대체_지표는_처음에_0이다() {
        assertThat(counter("processor.ingest.clamped")).isZero();
    }

    @Test
    void 먼_미래의_ts_ingest_ms는_stream_time을_밀지_않아_다른_키가_정리되지_않는다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 2 * DAY_MS, "KAL456"));

        assertThat(tombstonesOf("aaaaaa")).isEmpty();
        assertThat(signalLostOf("aaaaaa")).isEmpty();
        assertThat(ctxOf("aaaaaa")).isNotNull();
        assertThat(counter("processor.ingest.clamped")).isEqualTo(1.0);
    }

    @Test
    void 대체된_뒤에도_같은_키의_정상_레코드는_처리된다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + 2 * DAY_MS, "KAL456"));
        send(airborne("aaaaaa", INGEST_MS + MIN_MS, "KAL123"));

        assertThat(ctxOf("aaaaaa").lastTsEventMs()).isEqualTo(INGEST_MS + MIN_MS - 1000);
        assertThat(tombstonesOf("aaaaaa")).isEmpty();
    }

    @Test
    void 기준_이내로_앞선_값은_stream_time을_진행시킨다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + DAY_MS - MIN_MS, "KAL456"));

        assertThat(tombstonesOf("aaaaaa")).hasSize(1);
        assertThat(counter("processor.ingest.clamped")).isZero();
    }

    @Test
    void 기준과_정확히_같게_앞선_값도_그대로_쓴다() {
        send(airborne("aaaaaa", INGEST_MS, "KAL123"));
        send(airborne("bbbbbb", INGEST_MS + DAY_MS, "KAL456"));

        assertThat(tombstonesOf("aaaaaa")).hasSize(1);
        assertThat(counter("processor.ingest.clamped")).isZero();
    }

    // ---- 편명 이어받기 ----

    private static final long CALLSIGN_CARRY_MS = 600_000L;

    private AircraftReport identifiedAt(
            double lat, long offsetMs, String callsign, String registration) {
        return base().lat(lat)
                .tsEventMs(EVENT_MS + offsetMs)
                .tsIngestMs(INGEST_MS + offsetMs)
                .altBaroFt(10000)
                .onGround(false)
                .callsign(callsign)
                .registration(registration)
                .build();
    }

    private AircraftReport identifiedAt(long offsetMs, String callsign, String registration) {
        return identifiedAt(37.5, offsetMs, callsign, registration);
    }

    private List<AircraftState> readStates(TestOutputTopic<String, String> topic) {
        return topic.readValuesToList().stream()
                .map(v -> Json.fromJson(v, AircraftState.class))
                .toList();
    }

    @Test
    void 편명이_없는_점은_한도_안의_직전_편명으로_clean과_state에_채워진다() {
        send(identifiedAt(0, "KAL123", null));
        send(identifiedAt(5 * MIN_MS, null, null));

        assertThat(readStates(clean))
                .extracting(AircraftState::callsign)
                .containsExactly("KAL123", "KAL123");
        assertThat(readStates(state))
                .extracting(AircraftState::callsign)
                .containsExactly("KAL123", "KAL123");
    }

    @Test
    void 한도와_같은_간격이면_직전_편명을_채운다() {
        send(identifiedAt(0, "KAL123", null));
        send(identifiedAt(CALLSIGN_CARRY_MS, null, null));

        assertThat(readStates(state))
                .extracting(AircraftState::callsign)
                .containsExactly("KAL123", "KAL123");
    }

    @Test
    void 한도를_1ms_넘기면_채우지_않지만_보관_값은_남는다() {
        send(identifiedAt(0, "KAL123", null));
        send(identifiedAt(CALLSIGN_CARRY_MS + 1, null, null));

        List<AircraftState> states = readStates(state);

        assertThat(states.get(0).callsign()).isEqualTo("KAL123");
        assertThat(states.get(1).callsign()).isNull();
        assertThat(ctxOf("abc123").lastCallsign()).isEqualTo("KAL123");
    }

    @Test
    void 한도를_넘긴_뒤_새_편명이_오면_다시_이어받는다() {
        send(identifiedAt(0, "KAL123", null));
        send(identifiedAt(CALLSIGN_CARRY_MS + 1, null, null));
        send(identifiedAt(CALLSIGN_CARRY_MS + MIN_MS, "KAL456", null));
        send(identifiedAt(CALLSIGN_CARRY_MS + 2 * MIN_MS, null, null));

        assertThat(readStates(state))
                .extracting(AircraftState::callsign)
                .containsExactly("KAL123", null, "KAL456", "KAL456");
    }

    @Test
    void 늦은_점의_편명은_보관_값을_바꾸지_않는다() {
        send(identifiedAt(60_000, "KAL123", null));
        send(identifiedAt(0, "OLD999", null));
        send(identifiedAt(120_000, null, null));

        TrackContext ctx = ctxOf("abc123");

        assertThat(late("clean")).isEqualTo(1.0);
        assertThat(ctx.lastCallsign()).isEqualTo("KAL123");
        assertThat(ctx.lastCallsignTsMs()).isEqualTo(EVENT_MS + 60_000);
        assertThat(readStates(state))
                .extracting(AircraftState::callsign)
                .containsExactly("KAL123", "KAL123");
    }

    @Test
    void 보관된_값이_없으면_편명과_등록번호는_비어_있다() {
        send(identifiedAt(0, null, null));
        send(identifiedAt(MIN_MS, null, null));

        List<AircraftState> states = readStates(state);

        assertThat(states).extracting(AircraftState::callsign).containsOnlyNulls();
        assertThat(states).extracting(AircraftState::registration).containsOnlyNulls();
    }

    @Test
    void 등록번호는_편명_한도가_지나도_이어받는다() {
        send(identifiedAt(0, "KAL123", "HL1234"));
        send(identifiedAt(2 * CALLSIGN_CARRY_MS, null, null));

        List<AircraftState> states = readStates(state);

        assertThat(states.get(1).callsign()).isNull();
        assertThat(states.get(1).registration()).isEqualTo("HL1234");
    }

    @Test
    void 순간이동으로_보류된_점의_편명은_보관_값을_바꾸지_않는다() {
        send(identifiedAt(0, "KAL123", null));
        send(identifiedAt(41.5, 60_000, "TELE999", null));
        send(identifiedAt(120_000, null, null));

        assertThat(dropped(DlqReason.IMPLIED_SPEED_TOO_HIGH)).isEqualTo(1.0);
        assertThat(ctxOf("abc123").lastCallsign()).isEqualTo("KAL123");
        assertThat(readStates(state))
                .extracting(AircraftState::callsign)
                .containsExactly("KAL123", "KAL123");
    }
}
