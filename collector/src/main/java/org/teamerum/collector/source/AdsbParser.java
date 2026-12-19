package org.teamerum.collector.source;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.teamerum.common.Json;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.Icao24;

/** adsb.fi, adsb.lol 응답(JSON)을 AircraftReport로 변환 */
public final class AdsbParser {
    private static final int MAX_CALLSIGN_LENGTH = 8;

    private final Bbox bbox;

    public AdsbParser(Bbox bbox) {
        this.bbox = Objects.requireNonNull(bbox, "bbox");
    }

    /**
     * @param source AircraftReport.SOURCE_ADSB_FI 등
     * @param tsIngestMs 응답을 받은 시각(벽시계). source가 replay이면 쓰지 않고 응답의 now를 쓴다
     * @throws IllegalArgumentException JSON이 깨졌거나 now가 없을 때
     */
    public ParseResult parse(String body, String source, long tsIngestMs) {
        Response response = read(body);
        long now = response.now();
        // 리플레이의 now는 시뮬레이션 시계라서, 벽시계를 쓰면 ts_event_ms가 ts_ingest_ms보다 늦어질 수 있다
        long ingestMs = AircraftReport.SOURCE_REPLAY.equals(source) ? now : tsIngestMs;
        List<Ac> aircraft = response.ac() == null ? List.of() : response.ac();
        List<AircraftReport> reports = new ArrayList<>();
        Map<DropReason, Integer> dropped = new EnumMap<>(DropReason.class);
        for (Ac ac : aircraft) {
            if (ac == null) {
                continue;
            }
            AircraftReport report = toReport(ac, now, source, ingestMs, dropped);
            if (report != null) {
                reports.add(report);
            }
        }
        return new ParseResult(reports, dropped);
    }

    private AircraftReport toReport(
            Ac ac, long now, String source, long tsIngestMs, Map<DropReason, Integer> dropped) {
        String hex = text(ac.hex());
        if (hex != null && hex.trim().startsWith("~")) {
            return drop(dropped, DropReason.NON_ICAO_ADDRESS);
        }
        String icao24;
        try {
            icao24 = Icao24.of(hex).value();
        } catch (IllegalArgumentException e) {
            return drop(dropped, DropReason.INVALID_ICAO24);
        }

        Double lat = number(ac.lat());
        Double lon = number(ac.lon());
        if (lat == null || lon == null) {
            return drop(dropped, DropReason.NO_POSITION);
        }
        if (!bbox.contains(lat, lon)) {
            return drop(dropped, DropReason.OUT_OF_BBOX);
        }

        Object altBaro = ac.altBaro();
        Integer altBaroFt = null;
        Boolean onGround = null;
        if ("ground".equals(altBaro)) {
            onGround = true;
        } else if (altBaro instanceof Number n) {
            altBaroFt = (int) Math.round(n.doubleValue());
            onGround = false;
        }

        Double seenPos = number(ac.seenPos());
        long tsEventMs = (seenPos == null) ? now : now - Math.round(seenPos * 1000);

        return AircraftReport.builder()
                .icao24(icao24)
                .callsign(callsign(text(ac.flight())))
                .registration(blankToNull(text(ac.r())))
                .lat(lat)
                .lon(lon)
                .altBaroFt(altBaroFt)
                .altGeomFt(roundedInt(ac.altGeom()))
                .gsKt(number(ac.gs()))
                .trackDeg(number(ac.track()))
                .vrateFpm(roundedInt(ac.baroRate()))
                .onGround(onGround)
                .squawk(blankToNull(text(ac.squawk())))
                .tsEventMs(tsEventMs)
                .tsIngestMs(tsIngestMs)
                .source(source)
                .sigType(blankToNull(text(ac.type())))
                .build();
    }

    private static AircraftReport drop(Map<DropReason, Integer> dropped, DropReason reason) {
        dropped.merge(reason, 1, Integer::sum);
        return null;
    }

    private static Response read(String body) {
        Response response;
        try {
            response = Json.fromJson(body, Response.class);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("invalid adsb response", e);
        }
        if (response == null || response.now() == null) {
            throw new IllegalArgumentException("adsb response has no 'now'");
        }
        return response;
    }

    private static String callsign(String raw) {
        String value = blankToNull(raw);
        if (value == null) {
            return null;
        }
        value = value.toUpperCase(Locale.ROOT);
        return value.length() > MAX_CALLSIGN_LENGTH
                ? value.substring(0, MAX_CALLSIGN_LENGTH)
                : value;
    }

    private static String blankToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String text(Object value) {
        return (value instanceof String s) ? s : null;
    }

    private static Double number(Object value) {
        return (value instanceof Number n) ? n.doubleValue() : null;
    }

    private static Integer roundedInt(Object value) {
        Double d = number(value);
        return (d == null) ? null : (int) Math.round(d);
    }

    record Response(Long now, List<Ac> ac) {}

    record Ac(
            Object hex,
            Object lat,
            Object lon,
            Object altBaro,
            Object altGeom,
            Object gs,
            Object track,
            Object baroRate,
            Object flight,
            Object squawk,
            Object r,
            Object type,
            Object seenPos) {}
}
