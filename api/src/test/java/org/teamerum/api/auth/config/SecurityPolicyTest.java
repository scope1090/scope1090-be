package org.teamerum.api.auth.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.teamerum.api.auth.service.JwtTokenService;
import org.teamerum.common.Json;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SecurityPolicyTest {

    @LocalServerPort int port;

    @Autowired JwtTokenService tokens;

    @ParameterizedTest(name = "{0} {1} [{2}] -> {3}")
    @CsvSource({
        "GET,/api/v1/status,NONE,401",
        "GET,/api/v1/status,USER,403",
        "GET,/api/v1/status,ADMIN,PASS",
        "POST,/api/v1/agent/query,NONE,401",
        "POST,/api/v1/agent/query,USER,PASS",
        "POST,/api/v1/agent/query,ADMIN,PASS",
        "GET,/api/v1/me,NONE,401",
        "GET,/api/v1/watch-items,NONE,401",
        "GET,/api/v1/watch-items,USER,PASS",
        "DELETE,/api/v1/watch-items/1,ADMIN,PASS",
        "GET,/api/v1/aircraft/search?q=a,NONE,PASS",
        "GET,/api/v1/airports/RKSI/traffic,NONE,PASS",
        "GET,/api/v1/events,NONE,PASS",
        "GET,/ws/aircraft,NONE,PASS",
        "GET,/actuator/health,NONE,PASS",
        "GET,/error,NONE,PASS",
        "POST,/api/v1/auth/signup,NONE,PASS",
        "GET,/api/v1/undefined,NONE,401",
        "GET,/api/v1/undefined,USER,403",
        "GET,/api/v1/undefined,ADMIN,403",
    })
    void 경로별_접근_정책(String method, String path, String role, String expected) throws Exception {
        var response = send(method, path, role);

        if (expected.equals("PASS")) {
            assertThat(response.statusCode()).isNotIn(401, 403);
        } else {
            assertThat(response.statusCode()).isEqualTo(Integer.parseInt(expected));
        }
    }

    @Test
    void 인증이_없으면_401_UNAUTHORIZED_표준_오류를_돌려준다() throws Exception {
        var response = send("GET", "/api/v1/status", "NONE");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate")).hasValue("Bearer");
        assertThat(code(response)).isEqualTo("UNAUTHORIZED");
    }

    @Test
    void 권한이_부족하면_403_FORBIDDEN_표준_오류를_돌려준다() throws Exception {
        var response = send("GET", "/api/v1/status", "USER");

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.headers().firstValue("WWW-Authenticate")).isEmpty();
        assertThat(code(response)).isEqualTo("FORBIDDEN");
    }

    @Test
    void 잘못된_토큰은_보호된_경로에서_401이다() throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/status"))
                        .header("Authorization", "Bearer garbage")
                        .build();

        var response =
                HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(401);
    }

    private String code(HttpResponse<String> response) {
        return Json.mapper().readTree(response.body()).get("error").get("code").asString();
    }

    private HttpResponse<String> send(String method, String path, String role) throws Exception {
        var builder =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .method(method, HttpRequest.BodyPublishers.noBody());
        if (!role.equals("NONE")) {
            builder.header("Authorization", "Bearer " + tokens.issue(1, role).value());
        }
        return HttpClient.newHttpClient()
                .send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
