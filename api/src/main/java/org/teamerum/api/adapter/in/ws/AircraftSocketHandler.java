package org.teamerum.api.adapter.in.ws;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.SessionLimitExceededException;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.teamerum.api.live.AircraftView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.live.Subscription;
import org.teamerum.common.Json;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;
import tools.jackson.databind.JsonNode;

@Component
public class AircraftSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(AircraftSocketHandler.class);
    private static final int DEFAULT_MAX_RESULTS = 2000;
    private static final int MAX_RESULTS_LIMIT = 3000;

    private final LiveIndex index;
    private final Clock clock;
    private final Counter slowClosed;
    private final Timer e2eLatency;
    private final long sendTimeLimitMs;
    private final int bufferSizeLimitBytes;
    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final ExecutorService flushExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public AircraftSocketHandler(
            LiveIndex index,
            Clock clock,
            MeterRegistry meters,
            @Value("${api.ws.send-time-limit-ms}") long sendTimeLimitMs,
            @Value("${api.ws.buffer-size-limit-bytes}") int bufferSizeLimitBytes) {
        this.index = index;
        this.clock = clock;
        this.slowClosed = Counter.builder("api.ws.slow.closed").register(meters);
        this.e2eLatency =
                Timer.builder("api.e2e.latency")
                        .description("emit_wall_ms부터 delta 송신까지의 종단 지연")
                        .publishPercentileHistogram()
                        .register(meters);
        Gauge.builder("api.ws.sessions", clients, Map::size).register(meters);
        this.sendTimeLimitMs = sendTimeLimitMs;
        this.bufferSizeLimitBytes = bufferSizeLimitBytes;
    }

    @PreDestroy
    void shutdown() {
        flushExecutor.shutdownNow();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        clients.put(
                session.getId(),
                new Client(
                        new ConcurrentWebSocketSessionDecorator(
                                session, (int) sendTimeLimitMs, bufferSizeLimitBytes)));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Client client = clients.remove(session.getId());
        if (client != null && client.subscription != null) {
            index.unsubscribe(client.subscription);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        Client client = clients.get(session.getId());
        if (client == null) {
            return;
        }
        JsonNode node;
        try {
            node = Json.mapper().readTree(message.getPayload());
        } catch (RuntimeException e) {
            sendControl(client, new WsMessages.Error("INVALID_PARAMETER", "malformed message"));
            return;
        }
        String type =
                node.isObject() && node.path("type").isString() ? node.get("type").asString() : "";
        switch (type) {
            case "subscribe" -> subscribe(client, node);
            case "unsubscribe" -> unsubscribe(client);
            case "ping" -> sendControl(client, new WsMessages.Pong());
            default ->
                    sendControl(
                            client,
                            new WsMessages.Error("INVALID_PARAMETER", "unknown message type"));
        }
    }

    @Scheduled(fixedDelayString = "${api.ws.flush-interval-ms}")
    void flush() {
        long now = clock.millis();
        for (Client client : clients.values()) {
            if (client.stuckSince(now, sendTimeLimitMs)) {
                closeSlow(client);
            } else if (client.subscription != null) {
                flushExecutor.execute(() -> flush(client));
            }
        }
    }

    void flush(Client client) {
        if (!client.sendLock.tryLock()) {
            return;
        }
        try {
            Subscription subscription = client.subscription;
            if (subscription == null) {
                return;
            }
            Subscription.Delta delta = subscription.drain();
            if (delta.isEmpty()) {
                return;
            }
            long streamNowMs = index.streamNowMs();
            sendSequenced(
                    client,
                    seq ->
                            new WsMessages.Delta(
                                    "delta",
                                    seq,
                                    streamNowMs,
                                    views(delta.upsert(), streamNowMs),
                                    delta.remove()));
            recordLatency(delta.upsert());
        } finally {
            client.sendLock.unlock();
        }
    }

    private void recordLatency(List<AircraftState> upserts) {
        long sentAtMs = clock.millis();
        for (AircraftState state : upserts) {
            Long emitWallMs = index.emitWallMs(state.icao24());
            if (emitWallMs != null) {
                e2eLatency.record(Math.max(0, sentAtMs - emitWallMs), TimeUnit.MILLISECONDS);
            }
        }
    }

    void flushNow() {
        clients.values().forEach(this::flush);
    }

    private void subscribe(Client client, JsonNode node) {
        Subscription next;
        try {
            next = parse(node);
        } catch (InvalidMessage e) {
            sendControl(client, new WsMessages.Error(e.code, e.getMessage()));
            return;
        }
        client.sendLock.lock();
        try {
            if (!index.ready() || index.streamNowMs() == null) {
                sendControl(client, new WsMessages.Error("NOT_READY", "index warming up"));
                return;
            }
            if (client.subscription != null) {
                index.unsubscribe(client.subscription);
            }
            Subscription.Snapshot snapshot = index.subscribe(next);
            client.subscription = next;
            long streamNowMs = index.streamNowMs();
            sendSequenced(
                    client,
                    seq ->
                            new WsMessages.Snapshot(
                                    "snapshot",
                                    seq,
                                    streamNowMs,
                                    snapshot.truncated(),
                                    views(snapshot.aircraft(), streamNowMs)));
        } finally {
            client.sendLock.unlock();
        }
    }

    private void unsubscribe(Client client) {
        client.sendLock.lock();
        try {
            if (client.subscription != null) {
                index.unsubscribe(client.subscription);
                client.subscription = null;
            }
        } finally {
            client.sendLock.unlock();
        }
    }

    private Subscription parse(JsonNode node) {
        JsonNode box = node.path("bbox");
        if (!box.isObject()) {
            throw new InvalidMessage("INVALID_BBOX", "bbox is required");
        }
        Bbox bbox;
        try {
            bbox =
                    new Bbox(
                            number(box, "min_lat"),
                            number(box, "min_lon"),
                            number(box, "max_lat"),
                            number(box, "max_lon"));
        } catch (IllegalArgumentException e) {
            throw new InvalidMessage("INVALID_BBOX", e.getMessage());
        }
        return new Subscription(
                bbox, minAlt(node.path("min_alt_ft")), maxResults(node.path("max_results")));
    }

    private static double number(JsonNode box, String name) {
        JsonNode value = box.path(name);
        if (!value.isNumber()) {
            throw new IllegalArgumentException(name + " must be a number");
        }
        return value.asDouble();
    }

    private static Integer minAlt(JsonNode value) {
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new InvalidMessage("INVALID_PARAMETER", "min_alt_ft must be an integer");
        }
        return value.asInt();
    }

    private static int maxResults(JsonNode value) {
        if (value.isMissingNode() || value.isNull()) {
            return DEFAULT_MAX_RESULTS;
        }
        if (!value.isIntegralNumber()
                || !value.canConvertToInt()
                || value.asInt() < 1
                || value.asInt() > MAX_RESULTS_LIMIT) {
            throw new InvalidMessage(
                    "INVALID_PARAMETER",
                    "max_results must be an integer in 1.." + MAX_RESULTS_LIMIT);
        }
        return value.asInt();
    }

    private static List<AircraftView> views(List<AircraftState> states, long streamNowMs) {
        return states.stream().map(state -> AircraftView.of(state, streamNowMs)).toList();
    }

    private void sendSequenced(Client client, java.util.function.LongFunction<Object> message) {
        long seq = ++client.seq;
        client.sendingSinceMs = clock.millis();
        try {
            send(client, message.apply(seq));
        } finally {
            client.sendingSinceMs = 0;
        }
    }

    private void sendControl(Client client, Object message) {
        send(client, message);
    }

    private void send(Client client, Object message) {
        try {
            client.session.sendMessage(new TextMessage(Json.toJson(message)));
        } catch (SessionLimitExceededException e) {
            closeSlow(client);
        } catch (IOException | RuntimeException e) {
            log.debug("WebSocket 송신 실패: session={}", client.session.getId(), e);
            closeQuietly(client);
        }
    }

    private void closeSlow(Client client) {
        if (client.slowClosed.compareAndSet(false, true)) {
            slowClosed.increment();
            log.warn("느린 WebSocket 클라이언트 종료: session={}", client.session.getId());
        }
        closeAsync(client);
    }

    // 막힌 세션의 close는 송신 세마포어 대기로 오래 걸리므로 flush 스케줄러 스레드 밖에서 수행
    private void closeAsync(Client client) {
        if (!client.closing.compareAndSet(false, true)) {
            return;
        }
        try {
            flushExecutor.execute(() -> {
                try {
                    closeQuietly(client);
                } finally {
                    client.closing.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            client.closing.set(false);
        }
    }

    private void closeQuietly(Client client) {
        try {
            client.session.close(CloseStatus.SESSION_NOT_RELIABLE);
        } catch (IOException | RuntimeException e) {
            log.debug("WebSocket 종료 실패: session={}", client.session.getId(), e);
        }
    }

    private static final class InvalidMessage extends RuntimeException {
        private final String code;

        InvalidMessage(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    static final class Client {
        private final WebSocketSession session;
        private final ReentrantLock sendLock = new ReentrantLock();
        private final AtomicBoolean slowClosed = new AtomicBoolean();
        private final AtomicBoolean closing = new AtomicBoolean();
        private volatile Subscription subscription;
        private volatile long sendingSinceMs;
        private long seq;

        Client(WebSocketSession session) {
            this.session = session;
        }

        boolean stuckSince(long now, long limitMs) {
            long since = sendingSinceMs;
            return since > 0 && now - since >= limitMs;
        }
    }
}
