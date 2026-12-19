package org.teamerum.api.event;

import java.util.List;

public record EventList(long streamNowMs, int count, List<EventView> events) {}
