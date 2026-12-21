package org.teamerum.api.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.teamerum.common.Json;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class AuthLoginLimitIT {

    private static final String SECRET = "integration-secret-integration-secret-12";

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add(
                "api.mysql.url",
                () ->
                        "jdbc:mysql://"
                                + MYSQL.getHost()
                                + ":"
                                + MYSQL.getMappedPort(3306)
                                + "/scope1090_data?connectionTimeZone=UTC");
        registry.add("api.mysql.username", () -> "root");
        registry.add("api.mysql.password", MYSQL::getPassword);
        registry.add("auth.jwt-secret", () -> SECRET);
        registry.add("auth.bcrypt-strength", () -> "4");
        registry.add("auth.login-limit-per-minute", () -> "3");
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    String email;

    @BeforeEach
    void seed() throws Exception {
        jdbc.execute("DELETE FROM scope1090_auth.users");
        email = "user-" + UUID.randomUUID() + "@example.com";
        var signup =
                "{\"email\":\""
                        + email
                        + "\",\"password\":\"correct-horse-1\",\"display_name\":\"정소현\"}";
        assertThat(post("/api/v1/auth/signup", signup).statusCode()).isEqualTo(201);
    }

    @Test
    void 같은_이메일로_한도를_넘기면_올바른_비밀번호도_429_RATE_LIMITED다() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(login(email, "wrong-password-1").statusCode()).isEqualTo(401);
        }

        var blocked = login(email, "correct-horse-1");

        assertThat(blocked.statusCode()).isEqualTo(429);
        var error = Json.mapper().readTree(blocked.body()).get("error");
        assertThat(error.get("code").asText()).isEqualTo("RATE_LIMITED");
        assertThat(blocked.body()).doesNotContain("access_token");
    }

    @Test
    void 대소문자만_다른_이메일도_같은_한도로_센다() throws Exception {
        login(email, "wrong-password-1");
        login(email.toUpperCase(), "wrong-password-1");
        login(" " + email + " ", "wrong-password-1");

        assertThat(login(email, "correct-horse-1").statusCode()).isEqualTo(429);
    }

    @Test
    void 다른_이메일은_영향을_받지_않는다() throws Exception {
        for (int i = 0; i < 4; i++) {
            login(email, "wrong-password-1");
        }

        assertThat(login("other-" + email, "wrong-password-1").statusCode()).isEqualTo(401);
    }

    @Test
    void 한도_안의_정상_로그인은_성공한다() throws Exception {
        assertThat(login(email, "correct-horse-1").statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> login(String email, String password) throws Exception {
        return post(
                "/api/v1/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
