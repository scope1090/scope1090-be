package org.teamerum.api.adapter.in.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.teamerum.api.TestStates;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;

class AircraftSocketHandlerTest {

    private static final String KOREA =
            "{\"min_lat\":33,\"min_lon\":124,\"max_lat\":39,\"max_lon\":132}";

    private final MutableClock clock = new MutableClock();
    private final LiveIndex index = new LiveIndex(clock);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final AircraftSocketHandler handler =
            new AircraftSocketHandler(index, clock, meters, 5_000, 1 << 20);

    private int sessions;

    private final class Client {
        final WebSocketSession session = mock(WebSocketSession.class);
        final List<JsonNode> received = new CopyOnWriteArrayList<>();

        Client() throws Exception {
            when(session.getId()).thenReturn("s" + (++sessions));
            doAnswer(
                            call -> {
                                TextMessage message = call.getArgument(0);
                                received.add(Json.mapper().readTree(message.getPayload()));
                                return null;
                            })
                    .when(session)
                    .sendMessage(any());
            handler.afterConnectionEstablished(session);
        }

        void send(String json) {
            handler.handleTextMessage(session, new TextMessage(json));
        }

        void subscribe(String bbox, String rest) {
            send("{\"type\":\"subscribe\",\"bbox\":" + bbox + rest + "}");
        }

        JsonNode last() {
            return received.get(received.size() - 1);
        }
    }

    private void ready() {
        index.apply(TestStates.at("71be01", 5_000, 37.5, 126.5, 30_000));
        index.markReady();
    }

    @Test
    void 준비_전_구독은_NOT_READY이고_연결은_유지된다() throws Exception {
        Client client = new Client();

        client.subscribe(KOREA, "");

        assertThat(client.last().get("type").asString()).isEqualTo("error");
        assertThat(client.last().get("code").asString()).isEqualTo("NOT_READY");
    }

    @Test
    void 구독하면_snapshot을_한_번_보내고_AircraftView를_담는다() throws Exception {
        ready();
        Client client = new Client();

        client.subscribe(KOREA, "");

        JsonNode snapshot = client.last();
        assertThat(client.received).hasSize(1);
        assertThat(snapshot.get("type").asString()).isEqualTo("snapshot");
        assertThat(snapshot.get("seq").asLong()).isEqualTo(1);
        assertThat(snapshot.get("stream_now_ms").asLong()).isEqualTo(5_000);
        assertThat(snapshot.get("truncated").asBoolean()).isFalse();
        JsonNode aircraft = snapshot.get("aircraft").get(0);
        assertThat(aircraft.get("icao24").asString()).isEqualTo("71be01");
        assertThat(aircraft.get("age_sec").asLong()).isZero();
        assertThat(aircraft.get("stale").asBoolean()).isFalse();
        assertThat(aircraft.get("quality").asString()).isEqualTo("OK");
    }

    @Test
    void 영역이_비어도_snapshot은_보낸다() throws Exception {
        ready();
        Client client = new Client();

        client.subscribe("{\"min_lat\":0,\"min_lon\":0,\"max_lat\":1,\"max_lon\":1}", "");

        assertThat(client.last().get("aircraft")).isEmpty();
    }

    @Test
    void 변경이_있을_때만_delta를_보내고_seq는_1씩_늘어난다() throws Exception {
        ready();
        Client client = new Client();
        client.subscribe(KOREA, "");

        handler.flushNow();
        assertThat(client.received).hasSize(1);

        index.apply(TestStates.at("71be02", 6_000, 37.6, 126.6, null));
        index.remove("71be01");
        handler.flushNow();

        JsonNode delta = client.last();
        assertThat(delta.get("type").asString()).isEqualTo("delta");
        assertThat(delta.get("seq").asLong()).isEqualTo(2);
        assertThat(delta.get("stream_now_ms").asLong()).isEqualTo(6_000);
        assertThat(delta.get("upsert").get(0).get("icao24").asString()).isEqualTo("71be02");
        assertThat(delta.get("remove").get(0).asString()).isEqualTo("71be01");

        handler.flushNow();
        assertThat(client.received).hasSize(2);
    }

    @Test
    void 세션_수_gauge는_연결과_종료에_따라_변한다() throws Exception {
        Client first = new Client();
        new Client();
        assertThat(meters.get("api.ws.sessions").gauge().value()).isEqualTo(2);

        handler.afterConnectionClosed(
                first.session, org.springframework.web.socket.CloseStatus.NORMAL);

        assertThat(meters.get("api.ws.sessions").gauge().value()).isEqualTo(1);
    }

    @Test
    void delta_송신_시_emit_wall_ms가_있는_항공기만_종단_지연을_기록한다() throws Exception {
        ready();
        Client client = new Client();
        client.subscribe(KOREA, "");
        clock.now = 1_000_300;

        index.apply(TestStates.at("71be02", 6_000, 37.6, 126.6, null), 1_000_100L);
        index.apply(TestStates.at("71be03", 6_000, 37.7, 126.7, null));
        handler.flushNow();

        var timer = meters.get("api.e2e.latency").timer();
        assertThat(timer.count()).isEqualTo(1);
        assertThat(timer.totalTime(java.util.concurrent.TimeUnit.MILLISECONDS)).isEqualTo(200);
    }

    @Test
    void 재구독은_이전_구독을_교체하고_seq를_이어간다() throws Exception {
        ready();
        Client client = new Client();
        client.subscribe(KOREA, "");
        client.subscribe("{\"min_lat\":0,\"min_lon\":0,\"max_lat\":1,\"max_lon\":1}", "");

        assertThat(client.last().get("seq").asLong()).isEqualTo(2);
        assertThat(client.last().get("aircraft")).isEmpty();

        index.apply(TestStates.at("71be02", 6_000, 37.6, 126.6, null));
        handler.flushNow();

        assertThat(client.received).hasSize(2);
    }

    @Test
    void 구독을_해제하면_응답이_없고_이후_delta도_없으며_seq는_유지된다() throws Exception {
        ready();
        Client client = new Client();
        client.subscribe(KOREA, "");
        client.send("{\"type\":\"unsubscribe\"}");

        index.apply(TestStates.at("71be02", 6_000, 37.6, 126.6, null));
        handler.flushNow();
        assertThat(client.received).hasSize(1);

        client.subscribe(KOREA, "");
        assertThat(client.last().get("seq").asLong()).isEqualTo(2);
    }

    @Test
    void ping에는_pong으로_답한다() throws Exception {
        Client client = new Client();

        client.send("{\"type\":\"ping\"}");

        assertThat(client.last().get("type").asString()).isEqualTo("pong");
    }

    @Test
    void max_results를_넘으면_truncated이고_사전순으로_자른다() throws Exception {
        ready();
        index.apply(TestStates.at("71be02", 5_000, 37.6, 126.6, null));
        index.apply(TestStates.at("71be03", 5_000, 37.7, 126.7, null));
        Client client = new Client();

        client.subscribe(KOREA, ",\"max_results\":2");

        assertThat(client.last().get("truncated").asBoolean()).isTrue();
        assertThat(client.last().get("aircraft")).hasSize(2);
        assertThat(client.last().get("aircraft").get(1).get("icao24").asString())
                .isEqualTo("71be02");
    }

    @Test
    void min_alt_ft는_생략이나_null이면_필터가_없고_지정하면_고도_없는_항공기를_뺀다() throws Exception {
        ready();
        index.apply(TestStates.at("71be02", 5_000, 37.6, 126.6, null));
        Client client = new Client();

        client.subscribe(KOREA, ",\"min_alt_ft\":null");
        assertThat(client.last().get("aircraft")).hasSize(2);

        client.subscribe(KOREA, ",\"min_alt_ft\":0");
        assertThat(client.last().get("aircraft")).hasSize(1);
    }

    @Test
    void 잘못된_bbox는_INVALID_BBOX이고_기존_구독을_유지한다() throws Exception {
        ready();
        Client client = new Client();
        client.subscribe(KOREA, "");

        for (String bbox :
                List.of(
                        "null",
                        "{}",
                        "{\"min_lat\":\"33\",\"min_lon\":124,\"max_lat\":39,\"max_lon\":132}",
                        "{\"min_lat\":33,\"min_lon\":124,\"max_lat\":39}",
                        "{\"min_lat\":-91,\"min_lon\":124,\"max_lat\":39,\"max_lon\":132}",
                        "{\"min_lat\":33,\"min_lon\":124,\"max_lat\":91,\"max_lon\":132}",
                        "{\"min_lat\":33,\"min_lon\":-181,\"max_lat\":39,\"max_lon\":132}",
                        "{\"min_lat\":40,\"min_lon\":124,\"max_lat\":39,\"max_lon\":132}")) {
            client.subscribe(bbox, "");
            assertThat(client.last().get("code").asString()).as(bbox).isEqualTo("INVALID_BBOX");
        }

        index.apply(TestStates.at("71be02", 6_000, 37.6, 126.6, null));
        handler.flushNow();
        assertThat(client.last().get("type").asString()).isEqualTo("delta");
    }

    @Test
    void 날짜변경선을_넘는_bbox는_허용한다() throws Exception {
        ready();
        index.apply(TestStates.at("71be02", 5_000, 0.5, -179, null));
        Client client = new Client();

        client.subscribe("{\"min_lat\":0,\"min_lon\":178,\"max_lat\":1,\"max_lon\":-178}", "");

        assertThat(client.last().get("aircraft")).hasSize(1);
    }

    @Test
    void 잘못된_파라미터는_INVALID_PARAMETER다() throws Exception {
        ready();
        Client client = new Client();

        for (String rest :
                List.of(
                        ",\"max_results\":0",
                        ",\"max_results\":3001",
                        ",\"max_results\":1.5",
                        ",\"max_results\":\"10\"",
                        ",\"min_alt_ft\":1.5",
                        ",\"min_alt_ft\":\"10000\"")) {
            client.subscribe(KOREA, rest);
            assertThat(client.last().get("code").asString())
                    .as(rest)
                    .isEqualTo("INVALID_PARAMETER");
        }
        for (String message :
                List.of("not json", "[]", "{}", "{\"type\":\"nope\"}", "{\"type\":1}")) {
            client.send(message);
            assertThat(client.last().get("code").asString())
                    .as(message)
                    .isEqualTo("INVALID_PARAMETER");
        }
        client.subscribe(KOREA, ",\"max_results\":3000");
        assertThat(client.last().get("type").asString()).isEqualTo("snapshot");
    }

    @Test
    void 연결이_끊기면_구독이_해제된다() throws Exception {
        ready();
        Client client = new Client();
        client.subscribe(KOREA, "");

        handler.afterConnectionClosed(client.session, CloseStatus.NORMAL);
        index.apply(TestStates.at("71be02", 6_000, 37.6, 126.6, null));
        handler.flushNow();

        assertThat(client.received).hasSize(1);
    }

    @Test
    void 송신이_5초_이상_막힌_세션은_종료하고_횟수를_센다() throws Exception {
        ready();
        Client client = new Client();
        client.subscribe(KOREA, "");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(
                        call -> {
                            entered.countDown();
                            release.await();
                            return null;
                        })
                .when(client.session)
                .sendMessage(any());
        index.apply(TestStates.at("71be02", 6_000, 37.6, 126.6, null));
        Thread sender = Thread.ofVirtual().start(handler::flushNow);
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        handler.flush();
        verifyNotClosed(client);
        clock.now += 5_000;
        handler.flush();

        verify(client.session, timeout(5_000)).close(CloseStatus.SESSION_NOT_RELIABLE);
        assertThat(meters.get("api.ws.slow.closed").counter().count()).isEqualTo(1.0);
        release.countDown();
        sender.join();
    }

    @Test
    void 막힌_세션의_close가_오래_걸려도_flush는_다른_세션에_delta를_보낸다() throws Exception {
        ready();
        Client stuck = new Client();
        Client healthy = new Client();
        stuck.subscribe(KOREA, "");
        healthy.subscribe(KOREA, "");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch releaseSend = new CountDownLatch(1);
        CountDownLatch releaseClose = new CountDownLatch(1);
        doAnswer(
                        call -> {
                            entered.countDown();
                            releaseSend.await();
                            return null;
                        })
                .when(stuck.session)
                .sendMessage(any());
        doAnswer(
                        call -> {
                            releaseClose.await();
                            return null;
                        })
                .when(stuck.session)
                .close(any());
        index.apply(TestStates.at("71be02", 6_000, 37.6, 126.6, null));
        Thread sender = Thread.ofVirtual().start(handler::flushNow);
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
        clock.now += 5_000;
        index.apply(TestStates.at("71be03", 7_000, 37.7, 126.7, null));
        int before = healthy.received.size();

        Thread flusher = Thread.ofVirtual().start(handler::flush);
        flusher.join(2_000);

        assertThat(flusher.isAlive()).as("close가 flush 스레드를 막지 않는다").isFalse();
        verify(stuck.session, timeout(5_000)).close(CloseStatus.SESSION_NOT_RELIABLE);
        long deadline = System.currentTimeMillis() + 5_000;
        while (healthy.received.size() == before && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        assertThat(healthy.received.size()).isGreaterThan(before);
        assertThat(meters.get("api.ws.slow.closed").counter().count()).isEqualTo(1.0);
        releaseClose.countDown();
        releaseSend.countDown();
        sender.join();
    }

    private static void verifyNotClosed(Client client) throws Exception {
        org.mockito.Mockito.verify(client.session, org.mockito.Mockito.never()).close(any());
    }

    private static final class MutableClock extends Clock {
        long now = 1_000_000;

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(now);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
