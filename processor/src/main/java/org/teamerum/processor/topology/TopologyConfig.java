package org.teamerum.processor.topology;

import java.time.Duration;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.Topology;
import org.apache.kafka.streams.state.Stores;
import org.teamerum.common.geo.AirportIndex;
import org.teamerum.common.model.Topics;
import org.teamerum.processor.TrackProcessorMetrics;
import org.teamerum.processor.config.AirportIndexLoader;
import org.teamerum.processor.config.ProcessorProperties;
import org.teamerum.processor.domain.CorrectionRule;
import org.teamerum.processor.domain.CtxLifecycle;
import org.teamerum.processor.domain.GeofenceRule;
import org.teamerum.processor.domain.IdentityCarry;
import org.teamerum.processor.domain.OrderRule;
import org.teamerum.processor.domain.PhaseClassifier;
import org.teamerum.processor.domain.RapidDescentRule;
import org.teamerum.processor.domain.ReportValidator;
import org.teamerum.processor.domain.SignalLostRule;
import org.teamerum.processor.domain.TeleportRule;

public final class TopologyConfig {

    public static final String SOURCE_RAW = "source-raw";
    public static final String PROCESSOR = "track-processor";
    public static final String STORE_TRACK_CTX = "track-ctx";
    public static final String SINK_CLEAN = "sink-clean";
    public static final String SINK_STATE = "sink-state";
    public static final String SINK_EVENTS = "sink-events";
    public static final String SINK_DLQ = "sink-dlq";

    private static final int RAPID_DESCENT_MIN_ALT_FT = 2000;

    private TopologyConfig() {}

    public static Topology build(ProcessorProperties props, TrackProcessorMetrics metrics) {
        return apply(new Topology(), props, metrics);
    }

    public static Topology build(
            ProcessorProperties props, TrackProcessorMetrics metrics, AirportIndex airports) {
        return apply(new Topology(), props, metrics, airports);
    }

    public static Topology apply(
            Topology topology, ProcessorProperties props, TrackProcessorMetrics metrics) {
        return apply(
                topology,
                props,
                metrics,
                AirportIndexLoader.load(props.staticData().airportsCsv()));
    }

    public static Topology apply(
            Topology topology,
            ProcessorProperties props,
            TrackProcessorMetrics metrics,
            AirportIndex airports) {
        ReportValidator validator = new ReportValidator(props.validation().futureSkewMs());
        CorrectionRule correctionRule =
                new CorrectionRule(
                        props.validation().altMinFt(),
                        props.validation().altMaxFt(),
                        props.validation().speedMaxKt());
        OrderRule orderRule = new OrderRule(props.lateness().maxMs());
        TeleportRule teleportRule =
                new TeleportRule(
                        props.validation().maxImpliedSpeedKt(),
                        props.validation().consecutiveTeleportLimit());
        IdentityCarry identityCarry = new IdentityCarry(props.ctx().callsignCarryMs());
        GeofenceRule geofence =
                new GeofenceRule(
                        airports,
                        props.geofence().enterKm(),
                        props.geofence().exitKm(),
                        props.geofence().altMaxFt());
        int rapidDescentFpm = props.event().rapidDescentFpm();
        RapidDescentRule rapidDescent =
                new RapidDescentRule(
                        rapidDescentFpm, rapidDescentFpm / 2, RAPID_DESCENT_MIN_ALT_FT);
        SignalLostRule signalLost = new SignalLostRule(props.stale().signalLostMs());
        PhaseClassifier phaseClassifier =
                new PhaseClassifier(
                        props.phase().climbFpm(),
                        props.phase().descentFpm(),
                        props.phase().cruiseAltFt());
        CtxLifecycle lifecycle =
                new CtxLifecycle(props.stale().tombstoneMs(), props.ctx().retentionMs());
        Duration punctuateInterval = Duration.ofMillis(props.punctuate().intervalMs());

        topology.addSource(
                new IngestTimestampExtractor(
                        props.validation().maxIngestJumpMs(), metrics::recordIngestClamped),
                SOURCE_RAW,
                Topics.RAW);
        topology.addProcessor(
                PROCESSOR,
                () ->
                        new TrackProcessor(
                                validator,
                                orderRule,
                                teleportRule,
                                identityCarry,
                                correctionRule,
                                phaseClassifier,
                                lifecycle,
                                punctuateInterval,
                                airports,
                                props.takeoffAirportMatchKm(),
                                props.landingAirportMatchKm(),
                                geofence,
                                rapidDescent,
                                signalLost,
                                metrics),
                SOURCE_RAW);
        topology.addStateStore(
                Stores.keyValueStoreBuilder(
                        Stores.persistentKeyValueStore(STORE_TRACK_CTX),
                        Serdes.String(),
                        Serdes.ByteArray()),
                PROCESSOR);
        addSink(topology, SINK_CLEAN, Topics.CLEAN);
        addSink(topology, SINK_STATE, Topics.STATE);
        addSink(topology, SINK_EVENTS, Topics.EVENTS);
        addSink(topology, SINK_DLQ, Topics.DLQ);
        return topology;
    }

    private static void addSink(Topology topology, String name, String topic) {
        topology.addSink(name, topic, new StringSerializer(), new StringSerializer(), PROCESSOR);
    }
}
