package org.teamerum.processor.topology;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.processor.PunctuationType;
import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.processor.api.RecordMetadata;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.KeyValueStore;
import org.teamerum.common.Json;
import org.teamerum.common.geo.AirportIndex;
import org.teamerum.common.geo.AirportMatch;
import org.teamerum.common.model.AircraftEvent;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.DlqEnvelope;
import org.teamerum.common.model.DlqReason;
import org.teamerum.common.model.EventType;
import org.teamerum.common.model.Phase;
import org.teamerum.common.model.StateFlag;
import org.teamerum.common.model.Topics;
import org.teamerum.processor.TrackProcessorMetrics;
import org.teamerum.processor.domain.CorrectionResult;
import org.teamerum.processor.domain.CorrectionRule;
import org.teamerum.processor.domain.CtxLifecycle;
import org.teamerum.processor.domain.EmergencySquawk;
import org.teamerum.processor.domain.GeofenceRule;
import org.teamerum.processor.domain.GroundTransition;
import org.teamerum.processor.domain.IdentityCarry;
import org.teamerum.processor.domain.OrderRule;
import org.teamerum.processor.domain.PhaseClassifier;
import org.teamerum.processor.domain.RapidDescentRule;
import org.teamerum.processor.domain.Rejection;
import org.teamerum.processor.domain.ReportValidator;
import org.teamerum.processor.domain.SignalLostRule;
import org.teamerum.processor.domain.TeleportRule;
import org.teamerum.processor.domain.TrackContext;

public final class TrackProcessor implements Processor<String, String, String, String> {

    private static final List<String> COPIED_HEADERS = List.of("emit_wall_ms", "schema_version");

    private final ReportValidator validator;
    private final OrderRule orderRule;
    private final TeleportRule teleportRule;
    private final IdentityCarry identityCarry;
    private final CorrectionRule correctionRule;
    private final PhaseClassifier phaseClassifier;
    private final AirportIndex airports;
    private final double takeoffMatchKm;
    private final double landingMatchKm;
    private final GeofenceRule geofence;
    private final RapidDescentRule rapidDescent;
    private final SignalLostRule signalLost;
    private final TrackProcessorMetrics metrics;

    private ProcessorContext<String, String> context;
    private KeyValueStore<String, byte[]> store;

    private final CtxLifecycle lifecycle;
    private final Duration punctuateInterval;
    private String taskId;

    public TrackProcessor(
            ReportValidator validator,
            OrderRule orderRule,
            TeleportRule teleportRule,
            IdentityCarry identityCarry,
            CorrectionRule correctionRule,
            PhaseClassifier phaseClassifier,
            CtxLifecycle lifecycle,
            Duration punctuateInterval,
            AirportIndex airports,
            double takeoffMatchKm,
            double landingMatchKm,
            GeofenceRule geofence,
            RapidDescentRule rapidDescent,
            SignalLostRule signalLost,
            TrackProcessorMetrics metrics) {
        this.validator = validator;
        this.orderRule = orderRule;
        this.teleportRule = teleportRule;
        this.identityCarry = identityCarry;
        this.correctionRule = correctionRule;
        this.phaseClassifier = phaseClassifier;
        this.lifecycle = lifecycle;
        this.punctuateInterval = punctuateInterval;
        this.airports = airports;
        this.takeoffMatchKm = takeoffMatchKm;
        this.landingMatchKm = landingMatchKm;
        this.geofence = geofence;
        this.rapidDescent = rapidDescent;
        this.signalLost = signalLost;
        this.metrics = metrics;
    }

    @Override
    public void init(ProcessorContext<String, String> context) {
        this.context = context;
        this.store = context.getStateStore(TopologyConfig.STORE_TRACK_CTX);
        this.taskId = context.taskId().toString();
        context.schedule(punctuateInterval, PunctuationType.STREAM_TIME, this::sweep);
    }

    @Override
    public void process(Record<String, String> record) {
        metrics.recordIn();

        AircraftReport report = parse(record);
        if (report == null) {
            return;
        }

        Optional<Rejection> rejection = validator.validate(report);
        if (rejection.isPresent()) {
            toDlq(record, rejection.get().reason(), rejection.get().detail());
            return;
        }

        String key = report.icao24();
        TrackContext previous;
        try {
            previous = TrackContextCodec.deserialize(store.get(key));
        } catch (IllegalStateException e) {
            toDlq(record, DlqReason.INTERNAL_ERROR, "track-ctx unreadable");
            return;
        }

        TeleportRule.Check teleport = null;
        if (previous != null) {
            OrderRule.Order order =
                    orderRule.classify(previous.lastTsEventMs(), report.tsEventMs());
            switch (order) {
                case DUPLICATE -> {
                    metrics.recordDuplicate();
                    return;
                }
                case TOO_LATE -> {
                    metrics.recordTooLate();
                    toDlq(
                            record,
                            DlqReason.TOO_LATE,
                            "ts_event_ms="
                                    + report.tsEventMs()
                                    + " last_ts_event_ms="
                                    + previous.lastTsEventMs());
                    return;
                }
                case LATE -> {
                    forwardLate(record, key, report, previous);
                    return;
                }
                case IN_ORDER -> {}
            }
            teleport = teleportRule.check(previous, report.lat(), report.lon(), report.tsEventMs());
            if (teleport.verdict() == TeleportRule.Verdict.REJECTED) {
                rejectTeleport(record, key, report, previous, teleport);
                return;
            }
        }

        CorrectionResult corrected = correctionRule.apply(report);
        Phase phase = phaseClassifier.classify(corrected.report());
        IdentityCarry.Result identity =
                identityCarry.apply(
                        previous, report.callsign(), report.registration(), report.tsEventMs());
        AircraftReport identified =
                withIdentity(corrected.report(), identity.callsign(), identity.registration());

        TrackContext.Builder next =
                previous == null
                        ? TrackContext.builder().firstSeenMs(report.tsEventMs())
                        : previous.toBuilder();
        if (teleport != null) {
            next.teleportStreak(teleport.streak()).teleportCandidate(teleport.candidate());
        }
        Boolean onGround = corrected.report().onGround();
        Boolean previousOnGround = previous == null ? null : previous.lastOnGround();
        AircraftReport observed = corrected.report();

        String previousAirport = previous == null ? null : previous.inAirportIcao();
        GeofenceRule.Decision fence =
                geofence.evaluate(
                        previousAirport,
                        report.lat(),
                        report.lon(),
                        observed.altBaroFt(),
                        onGround != null ? onGround : previousOnGround);
        String currentAirport = previousAirport;
        if (fence.kind() == GeofenceRule.Kind.ENTER) {
            currentAirport = fence.airportIcao();
        } else if (fence.kind() == GeofenceRule.Kind.EXIT) {
            currentAirport = null;
        }

        String previousSquawk = previous == null ? null : previous.squawk();
        Optional<String> emergency = EmergencySquawk.detect(previousSquawk, observed.squawk());

        RapidDescentRule.Result descent =
                rapidDescent.evaluate(
                        previous != null && previous.rapidDescentActive(),
                        observed.vrateFpm(),
                        observed.altBaroFt());

        TrackContext updated =
                next.lastTsEventMs(report.tsEventMs())
                        .lastLat(report.lat())
                        .lastLon(report.lon())
                        .lastOnGround(onGround != null ? onGround : previousOnGround)
                        .lastSeenStreamMs(context.currentStreamTimeMs())
                        .signalLostEmitted(false)
                        .tombstoneEmitted(false)
                        .lastCallsign(identity.lastCallsign())
                        .lastCallsignTsMs(identity.lastCallsignTsMs())
                        .lastRegistration(identity.lastRegistration())
                        .inAirportIcao(currentAirport)
                        .squawk(EmergencySquawk.carry(previousSquawk, observed.squawk()))
                        .rapidDescentActive(descent.active())
                        .build();
        store.put(key, TrackContextCodec.serialize(updated));

        Set<StateFlag> flags = EnumSet.noneOf(StateFlag.class);
        flags.addAll(corrected.flags());
        if (teleport != null && teleport.verdict() == TeleportRule.Verdict.RESET) {
            flags.add(StateFlag.POS_RESET);
        }
        AircraftState state =
                AircraftState.of(identified, updated.firstSeenMs(), phase, List.copyOf(flags));
        forward(record, key, state.withLate(false), TopologyConfig.SINK_CLEAN);
        forward(record, key, state, TopologyConfig.SINK_STATE);
        emitGroundTransition(record, previous, previousOnGround, onGround, identified);
        emitGeofence(record, identified, fence);
        emergency.ifPresent(code ->
                emit(
                        record,
                        eventOf(
                                EventType.EMERGENCY_SQUAWK,
                                identified,
                                null,
                                Map.of("squawk", code))));
        if (descent.emit()) {
            emit(
                    record,
                    eventOf(
                            EventType.RAPID_DESCENT,
                            identified,
                            null,
                            Map.of("vrate_fpm", observed.vrateFpm())));
        }
    }

    private void emitGeofence(
            Record<String, String> input, AircraftReport current, GeofenceRule.Decision fence) {
        if (fence.kind() == GeofenceRule.Kind.NONE) {
            return;
        }
        EventType type =
                fence.kind() == GeofenceRule.Kind.ENTER
                        ? EventType.AIRPORT_ENTER
                        : EventType.AIRPORT_EXIT;
        Map<String, Object> details =
                fence.distanceKm() == null ? null : Map.of("distance_km", fence.distanceKm());
        emit(input, eventOf(type, current, fence.airportIcao(), details));
    }

    private static AircraftEvent eventOf(
            EventType type,
            AircraftReport current,
            String airportIcao,
            Map<String, Object> details) {
        return AircraftEvent.of(
                type,
                current.icao24(),
                current.callsign(),
                current.tsEventMs(),
                current.lat(),
                current.lon(),
                airportIcao,
                details);
    }

    private void emit(Record<String, String> input, AircraftEvent event) {
        context.forward(
                new Record<>(
                        event.icao24(),
                        Json.toJson(event),
                        input.timestamp(),
                        copyHeaders(input.headers())),
                TopologyConfig.SINK_EVENTS);
        metrics.recordEvent(event.type());
    }

    private void emitGroundTransition(
            Record<String, String> input,
            TrackContext previous,
            Boolean before,
            Boolean now,
            AircraftReport current) {
        Optional<EventType> detected = GroundTransition.detect(before, now);
        if (detected.isEmpty()) {
            return;
        }
        EventType type = detected.get();
        double lookupLat = type == EventType.TAKEOFF ? previous.lastLat() : current.lat();
        double lookupLon = type == EventType.TAKEOFF ? previous.lastLon() : current.lon();
        double maxKm = type == EventType.TAKEOFF ? takeoffMatchKm : landingMatchKm;
        Optional<AirportMatch> match = airports.nearest(lookupLat, lookupLon, maxKm);
        Map<String, Object> details = null;
        if (match.isPresent()) {
            details = new LinkedHashMap<>();
            details.put("airport_match_km", match.get().distanceKm());
        }
        emit(
                input,
                eventOf(type, current, match.map(m -> m.airport().ident()).orElse(null), details));
    }

    private static AircraftReport withIdentity(
            AircraftReport r, String callsign, String registration) {
        return new AircraftReport(
                r.schemaVersion(),
                r.icao24(),
                callsign,
                registration,
                r.lat(),
                r.lon(),
                r.altBaroFt(),
                r.altGeomFt(),
                r.gsKt(),
                r.trackDeg(),
                r.vrateFpm(),
                r.onGround(),
                r.squawk(),
                r.tsEventMs(),
                r.tsIngestMs(),
                r.source(),
                r.sigType());
    }

    private void rejectTeleport(
            Record<String, String> record,
            String key,
            AircraftReport report,
            TrackContext previous,
            TeleportRule.Check check) {
        TrackContext held =
                previous.toBuilder()
                        .teleportStreak(check.streak())
                        .teleportCandidate(check.candidate())
                        .build();
        store.put(key, TrackContextCodec.serialize(held));
        toDlq(
                record,
                DlqReason.IMPLIED_SPEED_TOO_HIGH,
                "lat="
                        + report.lat()
                        + " lon="
                        + report.lon()
                        + " ts_event_ms="
                        + report.tsEventMs()
                        + " streak="
                        + check.streak());
    }

    private void forwardLate(
            Record<String, String> record,
            String key,
            AircraftReport report,
            TrackContext previous) {
        metrics.recordLate();
        CorrectionResult corrected = correctionRule.apply(report);
        AircraftState state =
                AircraftState.of(
                        corrected.report(),
                        previous.firstSeenMs(),
                        phaseClassifier.classify(corrected.report()),
                        List.copyOf(corrected.flags()));
        forward(record, key, state.withLate(true), TopologyConfig.SINK_CLEAN);
    }

    @Override
    public void close() {
        if (taskId != null) {
            metrics.removeStoreSize(taskId);
        }
    }

    private AircraftReport parse(Record<String, String> record) {
        if (record.value() == null) {
            toDlq(record, DlqReason.PARSE_ERROR, "value is null");
            return null;
        }
        try {
            return Json.fromJson(record.value(), AircraftReport.class);
        } catch (RuntimeException e) {
            toDlq(record, DlqReason.PARSE_ERROR, e.getClass().getSimpleName());
            return null;
        }
    }

    private void forward(
            Record<String, String> input, String key, AircraftState value, String sink) {
        context.forward(
                new Record<>(
                        key, Json.toJson(value), input.timestamp(), copyHeaders(input.headers())),
                sink);
    }

    private void toDlq(Record<String, String> record, DlqReason reason, String detail) {
        metrics.recordDropped(reason);
        RecordMetadata meta = context.recordMetadata().orElse(null);
        DlqEnvelope envelope =
                DlqEnvelope.of(
                        reason,
                        detail,
                        meta == null ? Topics.RAW : meta.topic(),
                        meta == null ? -1 : meta.partition(),
                        meta == null ? -1L : meta.offset(),
                        record.value(),
                        context.currentStreamTimeMs());
        context.forward(
                new Record<String, String>(
                        null,
                        Json.toJson(envelope),
                        record.timestamp(),
                        copyHeaders(record.headers())),
                TopologyConfig.SINK_DLQ);
    }

    private static Headers copyHeaders(Headers source) {
        RecordHeaders copy = new RecordHeaders();
        for (String name : COPIED_HEADERS) {
            Header header = source.lastHeader(name);
            if (header != null) {
                copy.add(name, header.value());
            }
        }
        return copy;
    }

    private record SweepTarget(
            String key, TrackContext ctx, CtxLifecycle.Action action, boolean signalLost) {}

    private void sweep(long streamTimeMs) {
        // 순회 중에는 수정하지 않고 대상만 모은 뒤 처리
        List<SweepTarget> targets = new ArrayList<>();
        int total = 0;
        try (KeyValueIterator<String, byte[]> entries = store.all()) {
            while (entries.hasNext()) {
                KeyValue<String, byte[]> entry = entries.next();
                total++;
                TrackContext ctx;
                try {
                    ctx = TrackContextCodec.deserialize(entry.value);
                } catch (IllegalStateException e) {
                    continue; // 읽을 수 없는 값은 덮어쓰지 않고 건너뜀
                }
                CtxLifecycle.Action action = lifecycle.decide(ctx, streamTimeMs);
                boolean lost =
                        action != CtxLifecycle.Action.DELETE
                                && signalLost.shouldEmit(ctx, streamTimeMs);
                if (action != CtxLifecycle.Action.KEEP || lost) {
                    targets.add(new SweepTarget(entry.key, ctx, action, lost));
                }
            }
        }
        int deleted = 0;
        for (SweepTarget target : targets) {
            apply(target, streamTimeMs);
            if (target.action() == CtxLifecycle.Action.DELETE
                    || target.action() == CtxLifecycle.Action.TOMBSTONE_AND_DELETE) {
                deleted++;
            }
        }
        metrics.updateStoreSize(taskId, total - deleted);
    }

    private void apply(SweepTarget target, long streamTimeMs) {
        TrackContext ctx = target.ctx();
        if (target.signalLost()) {
            emitSignalLost(target.key(), ctx, streamTimeMs);
            ctx = ctx.toBuilder().signalLostEmitted(true).build();
        }
        switch (target.action()) {
            case TOMBSTONE -> {
                emitTombstone(target.key(), streamTimeMs);
                store.put(target.key(), TrackContextCodec.serialize(markTombstoned(ctx)));
            }
            case TOMBSTONE_AND_DELETE -> {
                emitTombstone(target.key(), streamTimeMs);
                store.delete(target.key());
            }
            case DELETE -> store.delete(target.key());
            case KEEP -> store.put(target.key(), TrackContextCodec.serialize(ctx));
        }
    }

    private void emitSignalLost(String key, TrackContext ctx, long streamTimeMs) {
        if (ctx.lastLat() == null || ctx.lastLon() == null) {
            return;
        }
        AircraftEvent event =
                AircraftEvent.of(
                        EventType.SIGNAL_LOST,
                        key,
                        identityCarry.carriedCallsign(ctx),
                        ctx.lastTsEventMs(),
                        ctx.lastLat(),
                        ctx.lastLon(),
                        ctx.inAirportIcao(),
                        Map.of("last_seen_ms", ctx.lastTsEventMs()));
        context.forward(
                new Record<String, String>(
                        key, Json.toJson(event), streamTimeMs, schemaVersionHeaders()),
                TopologyConfig.SINK_EVENTS);
        metrics.recordEvent(EventType.SIGNAL_LOST);
    }

    private static RecordHeaders schemaVersionHeaders() {
        RecordHeaders headers = new RecordHeaders();
        headers.add(
                "schema_version",
                String.valueOf(AircraftReport.SCHEMA_VERSION).getBytes(StandardCharsets.UTF_8));
        return headers;
    }

    private void emitTombstone(String key, long streamTimeMs) {
        context.forward(
                new Record<String, String>(key, null, streamTimeMs, schemaVersionHeaders()),
                TopologyConfig.SINK_STATE);
        metrics.recordTombstone();
    }

    private static TrackContext markTombstoned(TrackContext ctx) {
        return ctx.toBuilder()
                .tombstoneEmitted(true)
                .lastCallsign(null)
                .lastCallsignTsMs(null)
                .lastRegistration(null)
                .build();
    }
}
