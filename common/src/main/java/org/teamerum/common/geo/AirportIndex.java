package org.teamerum.common.geo;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 공항 메모리 인덱스 (SPEC 9.1). OurAirports airports.csv에서 정기편이 있는 대형/중형 공항만 읽는다.
 *
 * <p>컬럼은 헤더 이름으로 찾으므로 순서가 달라도 된다.
 */
public final class AirportIndex {

    private static final Set<String> TYPES = Set.of("large_airport", "medium_airport");
    private static final List<String> REQUIRED =
            List.of("ident", "type", "name", "latitude_deg", "longitude_deg", "scheduled_service");

    private final Map<String, Airport> byIdent;

    private AirportIndex(Map<String, Airport> byIdent) {
        this.byIdent = byIdent;
    }

    /**
     * CSV를 읽어 인덱스를 만든다. reader는 닫지 않는다.
     *
     * @throws IllegalArgumentException 헤더가 없거나 필수 컬럼이 없을 때
     * @throws UncheckedIOException 읽기에 실패했을 때
     */
    public static AirportIndex fromCsv(Reader reader) {
        try {
            CsvReader csv = new CsvReader(reader);
            List<String> header = nextNonBlank(csv);
            if (header == null) {
                throw new IllegalArgumentException("airports csv has no header");
            }
            Columns columns = Columns.of(header);

            Map<String, Airport> airports = new LinkedHashMap<>();
            for (List<String> row = nextNonBlank(csv); row != null; row = nextNonBlank(csv)) {
                Airport airport = toAirport(columns, row);
                if (airport != null) {
                    airports.putIfAbsent(airport.ident(), airport);
                }
            }
            return new AirportIndex(airports);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 인덱스에 들어 있는 공항 수 */
    public int size() {
        return byIdent.size();
    }

    /** 공항 코드로 찾는다. 대소문자를 구분하지 않고, 없으면 empty. */
    public Optional<Airport> byIcao(String ident) {
        if (ident == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byIdent.get(ident.trim().toUpperCase(Locale.ROOT)));
    }

    private static Airport toAirport(Columns c, List<String> row) {
        if (!TYPES.contains(c.get(row, "type")) || !"yes".equals(c.get(row, "scheduled_service"))) {
            return null;
        }
        String ident = c.get(row, "ident").toUpperCase(Locale.ROOT);
        Double lat = parseCoordinate(c.get(row, "latitude_deg"), 90);
        Double lon = parseCoordinate(c.get(row, "longitude_deg"), 180);
        if (ident.isEmpty() || lat == null || lon == null) {
            return null;
        }
        return new Airport(
                ident,
                c.get(row, "name"),
                lat,
                lon,
                parseInteger(c.get(row, "elevation_ft")),
                blankToNull(c.get(row, "iso_country")),
                blankToNull(c.get(row, "iata_code")));
    }

    private static Double parseCoordinate(String text, double limit) {
        try {
            double value = Double.parseDouble(text);
            return (Double.isFinite(value) && Math.abs(value) <= limit) ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseInteger(String text) {
        try {
            return Integer.valueOf(text.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String blankToNull(String text) {
        return text.isBlank() ? null : text;
    }

    /** 빈 줄을 건너뛰고 다음 레코드를 읽는다. 끝이면 null. */
    private static List<String> nextNonBlank(CsvReader csv) throws IOException {
        for (List<String> record = csv.next(); record != null; record = csv.next()) {
            if (!(record.size() == 1 && record.get(0).isEmpty())) {
                return record;
            }
        }
        return null;
    }

    /** 헤더 이름 → 위치. 없는 선택 컬럼은 빈 문자열로 읽힌다. */
    private static final class Columns {
        private final Map<String, Integer> index;

        private Columns(Map<String, Integer> index) {
            this.index = index;
        }

        static Columns of(List<String> header) {
            Map<String, Integer> index = new LinkedHashMap<>();
            for (int i = 0; i < header.size(); i++) {
                String name = header.get(i).replace("\uFEFF", "").trim();
                index.putIfAbsent(name, i);
            }
            for (String required : REQUIRED) {
                if (!index.containsKey(required)) {
                    throw new IllegalArgumentException(
                            "airports csv has no required column: " + required);
                }
            }
            return new Columns(index);
        }

        String get(List<String> row, String name) {
            Integer i = index.get(name);
            return (i == null || i >= row.size()) ? "" : row.get(i).trim();
        }
    }

    /** 따옴표 안의 쉼표, "" 이스케이프, 따옴표 안의 줄바꿈, CRLF를 처리하는 최소 CSV 파서 */
    private static final class CsvReader {
        private final Reader in;

        CsvReader(Reader in) {
            this.in = in;
        }

        /** 다음 레코드. 끝이면 null. 빈 줄은 빈 필드 하나인 레코드가 된다. */
        List<String> next() throws IOException {
            int c = in.read();
            if (c == -1) {
                return null;
            }
            List<String> fields = new ArrayList<>();
            StringBuilder field = new StringBuilder();
            boolean quoted = false;
            while (true) {
                if (quoted) {
                    if (c == -1) {
                        break;
                    }
                    if (c != '"') {
                        field.append((char) c);
                    } else {
                        int following = in.read();
                        if (following == '"') {
                            field.append('"');
                        } else {
                            quoted = false;
                            c = following;
                            continue;
                        }
                    }
                } else if (c == -1 || c == '\n') {
                    break;
                } else if (c == '"' && field.length() == 0) {
                    quoted = true;
                } else if (c == ',') {
                    fields.add(field.toString());
                    field.setLength(0);
                } else if (c != '\r') {
                    field.append((char) c);
                }
                c = in.read();
            }
            fields.add(field.toString());
            return fields;
        }
    }
}
