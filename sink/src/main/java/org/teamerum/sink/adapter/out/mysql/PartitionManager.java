package org.teamerum.sink.adapter.out.mysql;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "sink.mysql.partition.enabled", matchIfMissing = true)
public class PartitionManager {

    private static final Logger log = LoggerFactory.getLogger(PartitionManager.class);

    private final PartitionMapper mapper;
    private final Clock clock;
    private final int aheadDays;
    private final int retentionDays;
    private final Counter errors;

    public PartitionManager(
            PartitionMapper mapper,
            Clock clock,
            MeterRegistry meters,
            @Value("${sink.mysql.partition.ahead-days}") int aheadDays,
            @Value("${sink.mysql.partition.retention-days}") int retentionDays) {
        this.mapper = mapper;
        this.clock = clock;
        this.aheadDays = aheadDays;
        this.retentionDays = retentionDays;
        this.errors = Counter.builder("sink.partition.errors").register(meters);
    }

    @EventListener(ApplicationReadyEvent.class)
    void onReady() {
        Thread.ofVirtual().start(this::maintain);
    }

    @Scheduled(cron = "0 5 0 * * *", zone = "UTC")
    public void maintain() {
        try {
            LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
            PartitionPlan plan =
                    PartitionPlan.of(today, aheadDays, retentionDays, mapper.partitionNames());
            if (!plan.add().isEmpty()) {
                mapper.addPartitions(
                        plan.add().stream()
                                .map(day ->
                                        new PartitionMapper.NewPartition(
                                                PartitionPlan.name(day),
                                                PartitionPlan.lessThanMs(day),
                                                day.toString()))
                                .toList());
                log.info("track_points 파티션 추가: {}", plan.add());
            }
            for (String name : List.copyOf(plan.drop())) {
                mapper.dropPartition(name);
                log.info("track_points 파티션 삭제: {}", name);
            }
        } catch (RuntimeException e) {
            errors.increment();
            log.error("track_points 파티션 관리 실패", e);
        }
    }
}
