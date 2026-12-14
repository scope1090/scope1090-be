package org.teamerum.collector.source;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.teamerum.collector.config.CollectorProperties;

@Component
public class AdsbAdapter {

    private static final String PATH = "/lat/{lat}/lon/{lon}/dist/{nm}";

    private final RestClient client;
    private final long backoffMs;
    private final long maxMs;

    public AdsbAdapter(CollectorProperties props) {
        CollectorProperties.Adsb adsb = props.adsb();
        HttpClient http =
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(Duration.ofMillis(adsb.connectTimeoutMs()))
                        .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofMillis(adsb.readTimeoutMs()));
        this.client = RestClient.builder().baseUrl(adsb.baseUrl()).requestFactory(factory).build();
        this.backoffMs = adsb.rateLimitBackoffMs();
        this.maxMs = adsb.rateLimitMaxMs();
    }

    /** 원 하나를 호출 */
    public FetchResult fetch(CollectorProperties.Circle circle) {
        try {
            return client.get()
                    .uri(PATH, circle.lat(), circle.lon(), circle.nm())
                    .exchange((request, response) -> toResult(response));
        } catch (RuntimeException e) {
            return new FetchResult.Failed("request failed: " + e.getClass().getSimpleName());
        }
    }

    private FetchResult toResult(ClientHttpResponse response) throws java.io.IOException {
        int status = response.getStatusCode().value();
        if (status == 200) {
            String body =
                    new String(
                            response.getBody().readAllBytes(),
                            java.nio.charset.StandardCharsets.UTF_8);
            return body.isBlank()
                    ? new FetchResult.Failed("empty body")
                    : new FetchResult.Success(body);
        }
        if (status == 429) {
            return new FetchResult.RateLimited(waitMs(response.getHeaders()));
        }
        return new FetchResult.Failed("http " + status);
    }

    /** Retry-After(초 단위 숫자)를 쓰고, 없거나 읽을 수 없으면 기본값. 최대값으로 제한. */
    private long waitMs(HttpHeaders headers) {
        String value = headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (value != null) {
            try {
                long seconds = Long.parseLong(value.trim());
                if (seconds >= 0) {
                    return Math.min(Math.max(seconds * 1000, backoffMs), maxMs);
                }
            } catch (NumberFormatException ignored) {
                // 날짜 형식 등은 기본값
            }
        }
        return backoffMs;
    }
}
