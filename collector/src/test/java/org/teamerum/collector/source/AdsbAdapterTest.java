package org.teamerum.collector.source;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.teamerum.collector.config.CollectorProperties;
import org.teamerum.common.geo.Bbox;

class AdsbAdapterTest {

    private static final CollectorProperties.Circle CIRCLE =
            new CollectorProperties.Circle(36.0, 125.0, 250);

    private HttpServer server;
    private final AtomicReference<String> lastPath = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String body = "{}";
    private volatile String retryAfter;
    private volatile long delayMs;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    lastPath.set(exchange.getRequestURI().getPath());
                    if (delayMs > 0) {
                        try {
                            Thread.sleep(delayMs);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    if (retryAfter != null) {
                        exchange.getResponseHeaders().add("Retry-After", retryAfter);
                    }
                    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
                    if (bytes.length > 0) {
                        try (OutputStream out = exchange.getResponseBody()) {
                            out.write(bytes);
                        }
                    }
                    exchange.close();
                });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void 정상_응답이면_본문을_돌려주고_주소_형식이_맞다() {
        body = "{\"ac\":[],\"now\":1,\"total\":0}";

        FetchResult result = adapter(5000).fetch(CIRCLE);

        assertThat(result).isEqualTo(new FetchResult.Success(body));
        assertThat(lastPath.get()).isEqualTo("/lat/36.0/lon/125.0/dist/250");
    }

    @Test
    void http429에_Retry_After_초가_있으면_그_값을_밀리초로_돌려준다() {
        status = 429;
        body = "";
        retryAfter = "30";

        assertThat(adapter(5000).fetch(CIRCLE)).isEqualTo(new FetchResult.RateLimited(30000));
    }

    @Test
    void http429의_Retry_After가_기본_대기값보다_작으면_기본_대기값을_쓴다() {
        status = 429;
        body = "";
        retryAfter = "3";

        assertThat(adapter(5000).fetch(CIRCLE)).isEqualTo(new FetchResult.RateLimited(10000));
    }

    @Test
    void http429의_Retry_After가_0이면_기본_대기값을_쓴다() {
        status = 429;
        body = "";
        retryAfter = "0";

        assertThat(adapter(5000).fetch(CIRCLE)).isEqualTo(new FetchResult.RateLimited(10000));
    }

    @Test
    void http429에_Retry_After가_없으면_기본_대기값을_쓴다() {
        status = 429;
        body = "";

        assertThat(adapter(5000).fetch(CIRCLE)).isEqualTo(new FetchResult.RateLimited(10000));
    }

    @Test
    void http429의_Retry_After가_너무_크면_최대값으로_제한한다() {
        status = 429;
        body = "";
        retryAfter = "600";

        assertThat(adapter(5000).fetch(CIRCLE)).isEqualTo(new FetchResult.RateLimited(60000));
    }

    @Test
    void http429의_Retry_After가_날짜_형식이면_기본_대기값을_쓴다() {
        status = 429;
        body = "";
        retryAfter = "Wed, 21 Oct 2026 07:28:00 GMT";

        assertThat(adapter(5000).fetch(CIRCLE)).isEqualTo(new FetchResult.RateLimited(10000));
    }

    @Test
    void 그_외_상태_코드는_실패로_돌려준다() {
        status = 500;
        body = "error";

        assertThat(adapter(5000).fetch(CIRCLE)).isInstanceOf(FetchResult.Failed.class);
    }

    @Test
    void 읽기_타임아웃이_지나면_실패로_돌려준다() {
        delayMs = 1500;

        assertThat(adapter(300).fetch(CIRCLE)).isInstanceOf(FetchResult.Failed.class);
    }

    @Test
    void 서버에_연결할_수_없으면_실패로_돌려준다() {
        AdsbAdapter adapter = adapter(5000);
        server.stop(0);

        assertThat(adapter.fetch(CIRCLE)).isInstanceOf(FetchResult.Failed.class);
    }

    private AdsbAdapter adapter(long readTimeoutMs) {
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        CollectorProperties props =
                new CollectorProperties(
                        "adsb_fi",
                        new Bbox(33, 124, 39, 132),
                        new CollectorProperties.Adsb(
                                baseUrl,
                                5000,
                                1200,
                                10000,
                                60000,
                                3000,
                                readTimeoutMs,
                                List.of(CIRCLE)));
        return new AdsbAdapter(props);
    }
}
