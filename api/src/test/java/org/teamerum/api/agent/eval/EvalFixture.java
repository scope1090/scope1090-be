package org.teamerum.api.agent.eval;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.teamerum.api.agent.tool.AircraftTools;
import org.teamerum.api.agent.tool.AirportTools;
import org.teamerum.api.agent.tool.EventTools;
import org.teamerum.api.agent.tool.ToolRegistry;
import org.teamerum.api.agent.tool.TrackTools;
import org.teamerum.api.airport.AirportDirectory;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.AircraftReader;
import org.teamerum.api.port.EventReader;
import org.teamerum.api.port.TrackReader;
import org.teamerum.api.track.TrackPoint;
import org.teamerum.common.Json;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Phase;

public final class EvalFixture {

    public static final long STREAM_NOW_MS = 1_800_000_000_000L;
    public static final double AIRPORT_RADIUS_KM = 15;

    private static final String AIRPORTS_CSV =
            "id,ident,type,name,latitude_deg,longitude_deg,elevation_ft,scheduled_service\n"
                    + "1,RKSI,large_airport,Incheon International Airport,37.4602,126.4407,23,yes\n"
                    + "2,RKSS,large_airport,Gimpo International Airport,37.5583,126.7906,59,yes\n"
                    + "3,RKPK,large_airport,Gimhae International Airport,35.1795,128.9382,6,yes\n";

    private final LiveIndex index;
    private final List<AircraftState> aircraft;
    private final List<EventView> events;
    private final List<TrackPoint> track71be01;
    private final ToolRegistry registry;

    private EvalFixture(Path airportsCsv) {
        this.index = new LiveIndex(Clock.systemUTC());
        this.aircraft = buildAircraft();
        this.events = buildEvents();
        this.track71be01 = buildTrack71be01();
        aircraft.forEach(index::apply);
        index.markReady();

        AircraftReader aircraftReader = new FixtureAircraftReader();
        EventReader eventReader = new FixtureEventReader();
        TrackReader trackReader = new FixtureTrackReader();
        AirportDirectory airports = new AirportDirectory(airportsCsv.toString());
        this.registry =
                new ToolRegistry(
                        new AircraftTools(index, aircraftReader),
                        new EventTools(index, eventReader),
                        new AirportTools(index, eventReader, airports, AIRPORT_RADIUS_KM),
                        new TrackTools(trackReader));
    }

    public static EvalFixture create(Path dir) {
        try {
            Path csv = dir.resolve("airports.csv");
            Files.writeString(csv, AIRPORTS_CSV, StandardCharsets.UTF_8);
            return new EvalFixture(csv);
        } catch (IOException e) {
            throw new IllegalStateException("평가용 공항 파일을 만들 수 없습니다", e);
        }
    }

    public ToolRegistry registry() {
        return registry;
    }

    public LiveIndex index() {
        return index;
    }

    public List<AircraftState> aircraft() {
        return aircraft;
    }

    public List<EventView> events() {
        return events;
    }

    public List<TrackPoint> track71be01() {
        return track71be01;
    }

    private static AircraftState state(
            String icao24,
            String callsign,
            String registration,
            double lat,
            double lon,
            int altBaroFt,
            double gsKt,
            double trackDeg,
            int vrateFpm,
            boolean onGround,
            long ageSec,
            Phase phase) {
        long tsEvent = STREAM_NOW_MS - ageSec * 1000;
        return new AircraftState(
                1,
                icao24,
                callsign,
                registration,
                lat,
                lon,
                altBaroFt,
                null,
                gsKt,
                trackDeg,
                vrateFpm,
                onGround,
                null,
                tsEvent,
                tsEvent + 100,
                "adsb_fi",
                null,
                tsEvent - 600_000,
                phase,
                List.of(),
                null);
    }

    private static List<AircraftState> buildAircraft() {
        List<AircraftState> list = new ArrayList<>();
        list.add(
                state(
                        "71be01",
                        "KAL123",
                        "HL7777",
                        37.47,
                        126.45,
                        1500,
                        160.0,
                        150.0,
                        -700,
                        false,
                        3,
                        Phase.DESCENT));
        list.add(
                state(
                        "71be02",
                        "AAR456",
                        "HL8888",
                        37.80,
                        127.20,
                        31000,
                        450.0,
                        90.0,
                        0,
                        false,
                        5,
                        Phase.CRUISE));
        list.add(
                state(
                        "71be03",
                        "JJA789",
                        "HL8123",
                        35.18,
                        128.94,
                        800,
                        140.0,
                        355.0,
                        900,
                        false,
                        10,
                        Phase.CLIMB));
        list.add(
                state(
                        "71be04",
                        "TWB101",
                        "HL8200",
                        37.56,
                        126.79,
                        0,
                        0.0,
                        0.0,
                        0,
                        true,
                        8,
                        Phase.GROUND));
        list.add(
                state(
                        "71be05",
                        "ESR222",
                        "HL8300",
                        36.0,
                        128.0,
                        20000,
                        380.0,
                        200.0,
                        0,
                        false,
                        180,
                        Phase.CRUISE));
        AircraftState noName =
                state(
                        "71be06",
                        null,
                        null,
                        37.40,
                        126.50,
                        2000,
                        180.0,
                        270.0,
                        1200,
                        false,
                        2,
                        Phase.CLIMB);
        list.add(
                new AircraftState(
                        noName.schemaVersion(),
                        noName.icao24(),
                        noName.callsign(),
                        noName.registration(),
                        noName.lat(),
                        noName.lon(),
                        noName.altBaroFt(),
                        noName.altGeomFt(),
                        noName.gsKt(),
                        noName.trackDeg(),
                        noName.vrateFpm(),
                        noName.onGround(),
                        noName.squawk(),
                        noName.tsEventMs(),
                        STREAM_NOW_MS,
                        noName.source(),
                        noName.sigType(),
                        noName.firstSeenMs(),
                        noName.phase(),
                        noName.flags(),
                        noName.late()));
        list.add(
                state(
                        "71be07",
                        "STOP 777",
                        "HL9999",
                        33.5,
                        126.5,
                        25000,
                        420.0,
                        180.0,
                        0,
                        false,
                        6,
                        Phase.CRUISE));
        return List.copyOf(list);
    }

    private static EventView event(
            String id,
            String type,
            String icao24,
            String callsign,
            long minutesAgo,
            String airport) {
        return new EventView(
                id,
                type,
                icao24,
                callsign,
                STREAM_NOW_MS - minutesAgo * 60_000,
                null,
                null,
                airport,
                Json.mapper().createObjectNode());
    }

    private static List<EventView> buildEvents() {
        return List.of(
                event("e1", "TAKEOFF", "71be06", null, 10, "RKSI"),
                event("e2", "TAKEOFF", "71be01", "KAL123", 25, "RKSI"),
                event("e3", "LANDING", "71be01", "KAL123", 5, "RKSI"),
                event("e4", "LANDING", "71be02", "AAR456", 90, "RKSI"),
                event("e5", "LANDING", "71be03", "JJA789", 20, "RKPK"),
                event("e6", "EMERGENCY_SQUAWK", "71be05", "ESR222", 40, null),
                event("e7", "RAPID_DESCENT", "71be01", "KAL123", 8, null));
    }

    private static List<TrackPoint> buildTrack71be01() {
        long start = STREAM_NOW_MS - 600_000;
        List<TrackPoint> points = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            points.add(
                    new TrackPoint(
                            start + i * 10_000L,
                            37.60 - 0.002 * i,
                            126.55 - 0.001 * i,
                            3000 - 200 * i,
                            200.0 - 4 * i,
                            150.0));
        }
        long afterGap = start + 9 * 10_000L + 120_000L;
        double[] headings = {150.0, 130.0, 110.0, 90.0, 70.0, 55.0};
        for (int i = 0; i < headings.length; i++) {
            points.add(
                    new TrackPoint(
                            afterGap + i * 10_000L,
                            37.58 - 0.002 * i,
                            126.52 + 0.001 * i,
                            1200 - 100 * i,
                            165.0 - 2 * i,
                            headings[i]));
        }
        return List.copyOf(points);
    }

    private final class FixtureAircraftReader implements AircraftReader {

        @Override
        public Optional<AircraftState> find(String icao24) {
            return aircraft.stream().filter(state -> state.icao24().equals(icao24)).findFirst();
        }

        @Override
        public List<AircraftState> findIn(Bbox bbox) {
            return index.candidatesIn(bbox);
        }
    }

    private final class FixtureEventReader implements EventReader {

        @Override
        public List<EventView> find(EventQuery query) {
            return events.stream()
                    .filter(event -> query.type() == null || query.type().equals(event.type()))
                    .filter(event ->
                            query.icao24() == null || query.icao24().equals(event.icao24()))
                    .filter(event ->
                            query.airport() == null || query.airport().equals(event.airportIcao()))
                    .filter(event -> query.fromMs() == null || event.tsEventMs() >= query.fromMs())
                    .filter(event -> query.toMs() == null || event.tsEventMs() <= query.toMs())
                    .sorted(Comparator.comparingLong(EventView::tsEventMs).reversed())
                    .limit(query.limit())
                    .toList();
        }
    }

    private final class FixtureTrackReader implements TrackReader {

        @Override
        public List<TrackPoint> find(String icao24, long fromMs, long toMs) {
            if (!"71be01".equals(icao24)) {
                return List.of();
            }
            return track71be01.stream()
                    .filter(point -> point.tsEventMs() >= fromMs && point.tsEventMs() <= toMs)
                    .toList();
        }
    }
}
