package org.teamerum.api.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.teamerum.api.TestStates;
import org.teamerum.api.airport.AirportDirectory;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.EventReader;
import org.teamerum.api.port.EventStoreUnavailableException;

class AirportToolsTest {

    private static final String CSV =
            "id,ident,type,name,latitude_deg,longitude_deg,elevation_ft,scheduled_service\n"
                    + "1,RKSI,large_airport,Incheon,37.4602,126.4407,23,yes\n";
    private static final double RADIUS_KM = 15;

    @TempDir Path dir;

    private final LiveIndex index = new LiveIndex(Clock.systemUTC());
    private final FakeReader reader = new FakeReader();
    private AirportTools tools;

    @BeforeEach
    void setUp() throws IOException {
        Path file = dir.resolve("airports.csv");
        Files.writeString(file, CSV, StandardCharsets.UTF_8);
        tools = new AirportTools(index, reader, new AirportDirectory(file.toString()), RADIUS_KM);
    }

    @Test
    void 공항_반경_안_항공기와_이륙_착륙_건수를_돌려준다() {
        index.apply(TestStates.at("71be01", 10_000, 37.46, 126.44, 1_000));
        index.apply(TestStates.at("71be02", 10_000, 35.0, 129.0, 30_000));
        index.markReady();
        reader.byType.put(
                "TAKEOFF", List.of(event("e1", "TAKEOFF", 5_000), event("e2", "TAKEOFF", 7_000)));
        reader.byType.put("LANDING", List.of(event("e3", "LANDING", 6_000)));

        var result = tools.getAirportTraffic("call_1", "RKSI", 60);

        assertThat(result.status()).isEqualTo(ToolStatus.OK);
        assertThat(result.callId()).isEqualTo("call_1");
        var data = result.data();
        assertThat(data.streamNowMs()).isEqualTo(10_000L);
        assertThat(data.airport().icao()).isEqualTo("RKSI");
        assertThat(data.windowMin()).isEqualTo(60);
        assertThat(data.counts().aircraft()).isEqualTo(1);
        assertThat(data.counts().takeoff()).isEqualTo(2);
        assertThat(data.counts().landing()).isEqualTo(1);
        assertThat(data.aircraft())
                .extracting(view -> view.state().icao24())
                .containsExactly("71be01");
        assertThat(data.events()).extracting(EventView::eventId).containsExactly("e2", "e3", "e1");
        assertThat(data.aircraftTruncated()).isFalse();
        assertThat(data.eventsTruncated()).isFalse();
    }

    @Test
    void 조회_기간은_기준_시각에서_창_크기만큼_거슬러_올라간다() {
        index.apply(TestStates.state("71be01", 10_000_000));
        index.markReady();

        tools.getAirportTraffic("call_1", "RKSI", 10);

        assertThat(reader.queries)
                .extracting(EventQuery::fromMs)
                .containsOnly(10_000_000L - 10 * 60_000L);
        assertThat(reader.queries).extracting(EventQuery::airport).containsOnly("RKSI");
        assertThat(reader.queries)
                .extracting(EventQuery::type)
                .containsExactlyInAnyOrder("TAKEOFF", "LANDING");
    }

    @Test
    void 항공기와_이벤트_목록은_50건까지만_돌려주고_잘렸음을_표시한다() {
        IntStream.range(0, 60)
                .forEach(i ->
                        index.apply(
                                TestStates.at(
                                        String.format("71be%02x", i),
                                        10_000,
                                        37.46,
                                        126.44,
                                        1_000)));
        index.markReady();
        reader.byType.put("TAKEOFF", events("TAKEOFF", 40));
        reader.byType.put("LANDING", events("LANDING", 40));

        var data = tools.getAirportTraffic("call_1", "RKSI", 60).data();

        assertThat(data.counts().aircraft()).isEqualTo(60);
        assertThat(data.aircraft()).hasSize(50);
        assertThat(data.aircraftTruncated()).isTrue();
        assertThat(data.counts().takeoff()).isEqualTo(40);
        assertThat(data.counts().landing()).isEqualTo(40);
        assertThat(data.events()).hasSize(50);
        assertThat(data.eventsTruncated()).isTrue();
    }

    @Test
    void 반경_안에_아무것도_없어도_공항이_있으면_0건으로_응답한다() {
        index.apply(TestStates.at("71be02", 10_000, 35.0, 129.0, 30_000));
        index.markReady();

        var result = tools.getAirportTraffic("call_1", "RKSI", 60);

        assertThat(result.status()).isEqualTo(ToolStatus.OK);
        assertThat(result.data().counts().aircraft()).isZero();
        assertThat(result.data().events()).isEmpty();
    }

    @Test
    void 모르는_공항이면_no_data이다() {
        index.apply(TestStates.state("71be01", 10_000));
        index.markReady();

        var result = tools.getAirportTraffic("call_1", "RKPC", 60);

        assertThat(result.status()).isEqualTo(ToolStatus.NO_DATA);
    }

    @Test
    void 입력이_잘못되면_invalid_input이다() {
        index.apply(TestStates.state("71be01", 10_000));
        index.markReady();

        assertThat(tools.getAirportTraffic("call_1", "rksi", 60).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(tools.getAirportTraffic("call_2", "RKSI", 0).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(tools.getAirportTraffic("call_3", "RKSI", null).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
    }

    @Test
    void 인덱스가_준비되지_않았으면_unavailable이다() {
        var result = tools.getAirportTraffic("call_1", "RKSI", 60);

        assertThat(result.status()).isEqualTo(ToolStatus.UNAVAILABLE);
    }

    @Test
    void 공항_데이터가_없으면_unavailable이다() {
        var noAirports =
                new AirportTools(
                        index,
                        reader,
                        new AirportDirectory(dir.resolve("none.csv").toString()),
                        RADIUS_KM);
        index.apply(TestStates.state("71be01", 10_000));
        index.markReady();

        var result = noAirports.getAirportTraffic("call_1", "RKSI", 60);

        assertThat(result.status()).isEqualTo(ToolStatus.UNAVAILABLE);
    }

    @Test
    void 이벤트_저장소_장애면_unavailable이다() {
        index.apply(TestStates.state("71be01", 10_000));
        index.markReady();
        reader.failing = true;

        var result = tools.getAirportTraffic("call_1", "RKSI", 60);

        assertThat(result.status()).isEqualTo(ToolStatus.UNAVAILABLE);
    }

    private static EventView event(String id, String type, long tsEventMs) {
        return new EventView(id, type, "71be01", "KAL1", tsEventMs, null, null, "RKSI", null);
    }

    private static List<EventView> events(String type, int count) {
        return IntStream.range(0, count).mapToObj(i -> event(type + i, type, 1_000L + i)).toList();
    }

    private static final class FakeReader implements EventReader {

        final List<EventQuery> queries = new ArrayList<>();
        final java.util.Map<String, List<EventView>> byType = new java.util.HashMap<>();
        boolean failing;

        @Override
        public List<EventView> find(EventQuery query) {
            if (failing) {
                throw new EventStoreUnavailableException(new RuntimeException("down"));
            }
            queries.add(query);
            return byType.getOrDefault(query.type(), List.of());
        }
    }
}
