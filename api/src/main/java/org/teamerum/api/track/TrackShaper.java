package org.teamerum.api.track;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** 항적을 날짜변경선에서 끊고 필요하면 Douglas-Peucker로 줄이는 계산 */
public final class TrackShaper {

    private static final double DATE_LINE_JUMP_DEG = 180;
    private static final int SEARCH_ROUNDS = 40;
    private static final double MAX_TOLERANCE = 400;

    public record Shape(int originalCount, boolean simplified, List<List<TrackPoint>> segments) {}

    private TrackShaper() {}

    public static Shape shape(List<TrackPoint> points, boolean simplify, int maxPoints) {
        List<List<TrackPoint>> segments = split(points);
        if (!simplify || points.size() <= maxPoints) {
            return new Shape(points.size(), false, segments);
        }
        return new Shape(points.size(), true, reduce(segments, maxPoints));
    }

    static List<List<TrackPoint>> split(List<TrackPoint> points) {
        List<List<TrackPoint>> segments = new ArrayList<>();
        List<TrackPoint> current = null;
        TrackPoint previous = null;
        for (TrackPoint point : points) {
            if (previous == null || Math.abs(point.lon() - previous.lon()) > DATE_LINE_JUMP_DEG) {
                current = new ArrayList<>();
                segments.add(current);
            }
            current.add(point);
            previous = point;
        }
        return segments;
    }

    /** 허용 오차를 이분 탐색해 전체 점 수가 최대 maxPoints가 되는 가장 작은 값을 찾는 방식 */
    static List<List<TrackPoint>> reduce(List<List<TrackPoint>> segments, int maxPoints) {
        int floor = segments.stream().mapToInt(segment -> Math.min(segment.size(), 2)).sum();
        int target = Math.max(maxPoints, floor);
        double low = 0;
        double high = MAX_TOLERANCE;
        for (int round = 0; round < SEARCH_ROUNDS; round++) {
            double middle = (low + high) / 2;
            if (count(segments, middle) <= target) {
                high = middle;
            } else {
                low = middle;
            }
        }
        List<List<TrackPoint>> reduced = new ArrayList<>();
        for (List<TrackPoint> segment : segments) {
            reduced.add(select(segment, keep(segment, high)));
        }
        return reduced;
    }

    private static int count(List<List<TrackPoint>> segments, double tolerance) {
        int total = 0;
        for (List<TrackPoint> segment : segments) {
            for (boolean kept : keep(segment, tolerance)) {
                if (kept) {
                    total++;
                }
            }
        }
        return total;
    }

    private static List<TrackPoint> select(List<TrackPoint> segment, boolean[] keep) {
        List<TrackPoint> selected = new ArrayList<>();
        for (int i = 0; i < segment.size(); i++) {
            if (keep[i]) {
                selected.add(segment.get(i));
            }
        }
        return selected;
    }

    private static boolean[] keep(List<TrackPoint> segment, double tolerance) {
        int size = segment.size();
        boolean[] keep = new boolean[size];
        if (size <= 2) {
            java.util.Arrays.fill(keep, true);
            return keep;
        }
        double[] x = new double[size];
        double[] y = new double[size];
        double scale = Math.cos(Math.toRadians(segment.get(size / 2).lat()));
        for (int i = 0; i < size; i++) {
            x[i] = segment.get(i).lon() * scale;
            y[i] = segment.get(i).lat();
        }
        keep[0] = true;
        keep[size - 1] = true;
        Deque<int[]> ranges = new ArrayDeque<>();
        ranges.push(new int[] {0, size - 1});
        while (!ranges.isEmpty()) {
            int[] range = ranges.pop();
            int far = -1;
            double farDistance = tolerance;
            for (int i = range[0] + 1; i < range[1]; i++) {
                double distance = distance(x, y, i, range[0], range[1]);
                if (distance > farDistance) {
                    far = i;
                    farDistance = distance;
                }
            }
            if (far >= 0) {
                keep[far] = true;
                ranges.push(new int[] {range[0], far});
                ranges.push(new int[] {far, range[1]});
            }
        }
        return keep;
    }

    private static double distance(double[] x, double[] y, int point, int from, int to) {
        double dx = x[to] - x[from];
        double dy = y[to] - y[from];
        double length = Math.hypot(dx, dy);
        if (length == 0) {
            return Math.hypot(x[point] - x[from], y[point] - y[from]);
        }
        return Math.abs(dy * (x[point] - x[from]) - dx * (y[point] - y[from])) / length;
    }
}
