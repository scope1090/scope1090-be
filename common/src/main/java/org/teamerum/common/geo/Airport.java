package org.teamerum.common.geo;

/**
 * OurAirports 공항 한 곳. 값이 없는 선택 항목은 null이다.
 *
 * @param ident 공항 코드(대문자). 정기편이 있는 대형/중형 공항은 ICAO 코드다
 */
public record Airport(
        String ident,
        String name,
        double lat,
        double lon,
        Integer elevationFt,
        String isoCountry,
        String iataCode) {}
