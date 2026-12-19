package org.teamerum.processor;

import org.teamerum.processor.config.ProcessorProperties;
import org.teamerum.processor.config.ProcessorProperties.Ctx;
import org.teamerum.processor.config.ProcessorProperties.Event;
import org.teamerum.processor.config.ProcessorProperties.Geofence;
import org.teamerum.processor.config.ProcessorProperties.Lateness;
import org.teamerum.processor.config.ProcessorProperties.Phase;
import org.teamerum.processor.config.ProcessorProperties.Punctuate;
import org.teamerum.processor.config.ProcessorProperties.Stale;
import org.teamerum.processor.config.ProcessorProperties.StaticData;
import org.teamerum.processor.config.ProcessorProperties.Validation;

public final class TestProcessorProperties {

    private TestProcessorProperties() {}

    public static ProcessorProperties defaults() {
        return new ProcessorProperties(
                new Validation(1800.0, 3, -1500, 60000, 1500.0, 5000L, 86_400_000L),
                new Lateness(600_000L),
                new Stale(300_000L, 600_000L),
                new Ctx(1_800_000L, 600_000L),
                new Punctuate(30_000L),
                new Geofence(15.0, 20.0, 10000),
                10.0,
                10.0,
                new Phase(500, -500, 18000),
                new Event(-6000),
                new StaticData("../infra/data/airports.csv"));
    }
}
