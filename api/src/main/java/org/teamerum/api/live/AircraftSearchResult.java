package org.teamerum.api.live;

import java.util.List;

public record AircraftSearchResult(long streamNowMs, int count, List<AircraftView> aircraft) {}
