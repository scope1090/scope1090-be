package org.teamerum.collector.source;

import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.teamerum.collector.config.CollectorProperties;
import org.teamerum.common.model.AircraftReport;

/** 두 원을 순서대로 호출해서 해석·병합하는 한 주기 분량의 수집. */
@Component
public class AdsbPoller {

    private static final Logger log = LoggerFactory.getLogger(AdsbPoller.class);

    private final List<CollectorProperties.Circle> circles;
    private final long callGapMs;
    private final AdsbAdapter adapter;
    private final AdsbParser parser;
    private final Clock clock;
    private final LongConsumer sleeper;

    @Autowired
    public AdsbPoller(CollectorProperties props, AdsbAdapter adapter, Clock clock) {
        this(props, adapter, clock, AdsbPoller::sleepQuietly);
    }

    AdsbPoller(CollectorProperties props, AdsbAdapter adapter, Clock clock, LongConsumer sleeper) {
        this.circles = props.adsb().circles();
        this.callGapMs = props.adsb().callGapMs();
        this.adapter = adapter;
        this.parser = new AdsbParser(props.bbox());
        this.clock = clock;
        this.sleeper = sleeper;
    }

    /** 원 0 → 원 1 순서로 호출 */
    public PollResult pollOnce() {
        List<AircraftReport> collected = new ArrayList<>();
        Map<DropReason, Integer> dropped = new EnumMap<>(DropReason.class);
        int succeeded = 0;
        int failed = 0;
        long rateLimitWaitMs = 0;

        for (int i = 0; i < circles.size(); i++) {
            if (i > 0) {
                sleeper.accept(callGapMs);
            }
            FetchResult result = adapter.fetch(circles.get(i));

            if (result instanceof FetchResult.RateLimited limited) {
                rateLimitWaitMs = limited.waitMs();
                log.warn("circle {} rate limited, wait {} ms", i, rateLimitWaitMs);
                break;
            }
            if (result instanceof FetchResult.Success success) {
                try {
                    ParseResult parsed =
                            parser.parse(
                                    success.body(), AircraftReport.SOURCE_ADSB_FI, clock.millis());
                    collected.addAll(parsed.reports());
                    parsed.dropped().forEach((r, n) -> dropped.merge(r, n, Integer::sum));
                    succeeded++;
                } catch (IllegalArgumentException e) {
                    failed++;
                    log.warn("circle {} response invalid: {}", i, e.getMessage());
                }
            } else if (result instanceof FetchResult.Failed fail) {
                failed++;
                log.warn("circle {} fetch failed: {}", i, fail.reason());
            }
        }

        return new PollResult(
                ReportMerger.latestPerAircraft(collected),
                dropped,
                succeeded,
                failed,
                rateLimitWaitMs);
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
