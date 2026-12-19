package org.teamerum.api.live;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;

/** 2°×2° 셀 단위 위치 색인 (SPEC 9.5.3) */
final class CellIndex {

    private static final int ROWS = 90;
    private static final int COLUMNS = 180;

    private final Map<Long, Set<String>> idsByCell = new ConcurrentHashMap<>();

    static long cellOf(double lat, double lon) {
        return cellId(row(lat), column(lon));
    }

    static List<Long> cellsOf(Bbox bbox) {
        List<Long> cells = new ArrayList<>();
        int minRow = row(bbox.minLat());
        int maxRow = row(bbox.maxLat());
        int minColumn = column(bbox.minLon());
        int maxColumn = column(bbox.maxLon());
        for (int row = minRow; row <= maxRow; row++) {
            if (bbox.crossesDateLine()) {
                addColumns(cells, row, minColumn, COLUMNS - 1);
                addColumns(cells, row, 0, maxColumn);
            } else {
                addColumns(cells, row, minColumn, maxColumn);
            }
        }
        return cells;
    }

    void put(AircraftState previous, AircraftState current) {
        long cell = cellOf(current.lat(), current.lon());
        idsByCell.computeIfAbsent(cell, key -> ConcurrentHashMap.newKeySet()).add(current.icao24());
        if (previous != null) {
            long previousCell = cellOf(previous.lat(), previous.lon());
            if (previousCell != cell) {
                dropFrom(previousCell, previous.icao24());
            }
        }
    }

    void remove(AircraftState previous) {
        dropFrom(cellOf(previous.lat(), previous.lon()), previous.icao24());
    }

    List<String> idsIn(Bbox bbox) {
        List<String> ids = new ArrayList<>();
        for (long cell : cellsOf(bbox)) {
            Set<String> members = idsByCell.get(cell);
            if (members != null) {
                ids.addAll(members);
            }
        }
        return ids;
    }

    private void dropFrom(long cell, String icao24) {
        Set<String> members = idsByCell.get(cell);
        if (members != null) {
            members.remove(icao24);
        }
    }

    private static void addColumns(List<Long> cells, int row, int from, int to) {
        for (int column = from; column <= to; column++) {
            cells.add(cellId(row, column));
        }
    }

    private static long cellId(int row, int column) {
        return (long) row * COLUMNS + column;
    }

    private static int row(double lat) {
        return Math.min(ROWS - 1, (int) Math.floor((lat + 90) / 2));
    }

    private static int column(double lon) {
        return Math.min(COLUMNS - 1, (int) Math.floor((lon + 180) / 2));
    }
}
