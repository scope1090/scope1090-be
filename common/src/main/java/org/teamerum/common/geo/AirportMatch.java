package org.teamerum.common.geo;

/** 가장 가까운 공항과 거기까지의 거리(km) */
public record AirportMatch(Airport airport, double distanceKm) {}
