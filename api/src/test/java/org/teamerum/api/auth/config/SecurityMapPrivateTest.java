package org.teamerum.api.auth.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.teamerum.api.auth.service.JwtTokenService;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "auth.map-public=false")
class SecurityMapPrivateTest {

    @LocalServerPort int port;

    @Autowired JwtTokenService tokens;

    @ParameterizedTest(name = "{0} [{1}] -> {2}")
    @CsvSource({
        "/api/v1/aircraft/search?q=a,NONE,401",
        "/api/v1/aircraft/search?q=a,USER,PASS",
        "/api/v1/aircraft/search?q=a,ADMIN,PASS",
        "/api/v1/airports/RKSI/traffic,NONE,401",
        "/api/v1/airports/RKSI/traffic,USER,PASS",
        "/api/v1/events,NONE,401",
        "/api/v1/events,USER,PASS",
        "/api/v1/events,ADMIN,PASS",
        "/ws/aircraft,NONE,PASS",
        "/actuator/health,NONE,PASS",
        "/api/v1/status,USER,403",
        "/api/v1/status,ADMIN,PASS",
    })
    void 지도_REST가_비공개일_때의_접근_정책(String path, String role, String expected) throws Exception {
        var response = send(path, role);

        if (expected.equals("PASS")) {
            assertThat(response.statusCode()).isNotIn(401, 403);
        } else {
            assertThat(response.statusCode()).isEqualTo(Integer.parseInt(expected));
        }
    }

    private HttpResponse<String> send(String path, String role) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET();
        if (!role.equals("NONE")) {
            builder.header("Authorization", "Bearer " + tokens.issue(1, role).value());
        }
        return HttpClient.newHttpClient()
                .send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
