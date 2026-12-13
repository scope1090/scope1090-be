package org.teamerum.collector.source;

public sealed interface FetchResult {
    record Success(String body) implements FetchResult {}

    record RateLimited(long waitMs) implements FetchResult {}

    record Failed(String reason) implements FetchResult {}
}
