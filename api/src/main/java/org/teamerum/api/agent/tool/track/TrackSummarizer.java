package org.teamerum.api.agent.tool.track;

import org.teamerum.api.agent.tool.ToolInputs;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.teamerum.api.track.TrackPoint;
import org.teamerum.common.geo.GeoUtil;

public final class TrackSummarizer {

    private static final double KM_PER_NM = 1.852;
    private static final long GAP_AFTER_MS = 60_000;
    private static final double MIN_HEADING_STEP_DEG = 3;
    private static final double TURN_DEG = 90;

    private TrackSummarizer() {}

    public static Optional<TrackSummary> summarize(List<TrackPoint> input) {
        if (input.isEmpty()) {
            return Optional.empty();
        }
        List<TrackPoint> points =
                input.stream().sorted(Comparator.comparingLong(TrackPoint::tsEventMs)).toList();
        TrackPoint first = points.get(0);
        TrackPoint last = points.get(points.size() - 1);

        double distanceKm = 0;
        int gapCount = 0;
        List<TrackGap> gaps = new ArrayList<>();
        for (int i = 1; i < points.size(); i++) {
            TrackPoint from = points.get(i - 1);
            TrackPoint to = points.get(i);
            distanceKm += GeoUtil.haversineKm(from.lat(), from.lon(), to.lat(), to.lon());
            long intervalMs = to.tsEventMs() - from.tsEventMs();
            if (intervalMs > GAP_AFTER_MS) {
                gapCount++;
                if (gaps.size() < ToolInputs.MAX_ROWS) {
                    gaps.add(new TrackGap(from.tsEventMs(), to.tsEventMs(), intervalMs / 1000));
                }
            }
        }

        return Optional.of(
                new TrackSummary(
                        points.size(),
                        first.tsEventMs(),
                        last.tsEventMs(),
                        (last.tsEventMs() - first.tsEventMs()) / 1000,
                        round(distanceKm / KM_PER_NM),
                        maxAltitude(points),
                        avgAltitude(points),
                        maxSpeed(points),
                        avgSpeed(points),
                        turnCount(points),
                        gapCount + 1,
                        gapCount,
                        List.copyOf(gaps)));
    }

    private static Integer maxAltitude(List<TrackPoint> points) {
        return points.stream()
                .map(TrackPoint::altBaroFt)
                .filter(value -> value != null)
                .max(Integer::compare)
                .orElse(null);
    }

    private static Double avgAltitude(List<TrackPoint> points) {
        return points.stream()
                .map(TrackPoint::altBaroFt)
                .filter(value -> value != null)
                .mapToInt(Integer::intValue)
                .average()
                .stream()
                .boxed()
                .map(TrackSummarizer::round)
                .findFirst()
                .orElse(null);
    }

    private static Double maxSpeed(List<TrackPoint> points) {
        return points.stream()
                .map(TrackPoint::gsKt)
                .filter(value -> value != null)
                .max(Double::compare)
                .orElse(null);
    }

    private static Double avgSpeed(List<TrackPoint> points) {
        return points.stream()
                .map(TrackPoint::gsKt)
                .filter(value -> value != null)
                .mapToDouble(Double::doubleValue)
                .average()
                .stream()
                .boxed()
                .map(TrackSummarizer::round)
                .findFirst()
                .orElse(null);
    }

    private static int turnCount(List<TrackPoint> points) {
        int turns = 0;
        double run = 0;
        Double previous = null;
        for (TrackPoint point : points) {
            Double heading = point.trackDeg();
            if (heading == null) {
                turns += closeRun(run);
                run = 0;
                previous = null;
                continue;
            }
            if (previous != null) {
                double delta = ((heading - previous + 540) % 360) - 180;
                if (Math.abs(delta) >= MIN_HEADING_STEP_DEG) {
                    if (run != 0 && Math.signum(delta) != Math.signum(run)) {
                        turns += closeRun(run);
                        run = 0;
                    }
                    run += delta;
                }
            }
            previous = heading;
        }
        return turns + closeRun(run);
    }

    private static int closeRun(double run) {
        return Math.abs(run) >= TURN_DEG ? 1 : 0;
    }

    private static double round(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
