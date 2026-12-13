package org.teamerum.common.model;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 항공기 24비트 주소. 소문자 hex 6자로 정규화 (SPEC 5.1).
 * 정규화는 collector 어댑터에서 한 번만  */
public record Icao24(String value) {
    private static final Pattern FORMAT = Pattern.compile("^[0-9a-f]{6}$");

    public Icao24 {
        if (value == null || !FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("invalid icao24: " + value);
        }
    }

    /** 앞뒤 공백 제거 + 소문자 변환 후 검증한다. */
    public static Icao24 of(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("invalid icao24: null");
        }
        return new Icao24(raw.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return value;
    }
}
