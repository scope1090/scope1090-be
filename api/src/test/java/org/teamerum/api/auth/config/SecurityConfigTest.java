package org.teamerum.api.auth.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SecurityConfigTest {

    @LocalServerPort int port;

    @Test
    void 인증_없이_읽기_요청이_보안_필터에서_막히지_않는다() throws Exception {
        var response =
                send("GET", "/api/v1/aircraft?min_lat=33&min_lon=124&max_lat=39&max_lon=132");

        assertThat(response.statusCode()).isNotIn(401, 403);
        assertThat(response.headers().firstValue("WWW-Authenticate")).isEmpty();
    }

    @Test
    void CSRF_토큰_없이_보낸_POST가_보안_필터에서_막히지_않는다() throws Exception {
        var response = send("POST", "/api/v1/no-such-endpoint");

        assertThat(response.statusCode()).isNotIn(401, 403);
    }

    @Test
    void 세션_쿠키를_만들지_않는다() throws Exception {
        var response = send("GET", "/api/v1/status");

        assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
    }

    private HttpResponse<String> send(String method, String path) throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .method(method, HttpRequest.BodyPublishers.noBody())
                        .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
