package org.teamerum.api.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.teamerum.api.auth.service.JwtTokenService;
import org.teamerum.common.Json;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class AuthLoginIT {

    private static final String SECRET = "integration-secret-integration-secret-12";
    private static final String SIGNUP =
            "{\"email\":\"a@example.com\",\"password\":\"correct-horse-1\",\"display_name\":\"정소현\"}";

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
        registry.add("auth.login-limit-per-minute", () -> "1000");
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void seed() throws Exception {
        jdbc.execute("DELETE FROM scope1090_auth.users");
        assertThat(send("POST", "/api/v1/auth/signup", SIGNUP, null).statusCode()).isEqualTo(201);
    }

    @Test
    void 로그인하면_액세스_토큰을_받고_내_정보를_조회한다() throws Exception {
        var login = login("A@example.com", "correct-horse-1");

        assertThat(login.statusCode()).isEqualTo(200);
        var body = Json.mapper().readTree(login.body());
        assertThat(body.get("expires_in").asInt()).isEqualTo(900);
        String token = body.get("access_token").asText();

        var me = send("GET", "/api/v1/me", null, "Bearer " + token);

        assertThat(me.statusCode()).isEqualTo(200);
        var info = Json.mapper().readTree(me.body());
        assertThat(info.get("email").asText()).isEqualTo("a@example.com");
        assertThat(info.get("display_name").asText()).isEqualTo("정소현");
        assertThat(info.get("role").asText()).isEqualTo("USER");
        assertThat(me.body()).doesNotContain("hash").doesNotContain("password");
    }

    @Test
    void 틀린_비밀번호와_없는_계정은_같은_응답을_받는다() throws Exception {
        var wrongPassword = login("a@example.com", "wrong-password-1");
        var unknownAccount = login("none@example.com", "correct-horse-1");

        assertThat(wrongPassword.statusCode()).isEqualTo(401);
        assertThat(unknownAccount.statusCode()).isEqualTo(401);
        assertThat(unknownAccount.body()).isEqualTo(wrongPassword.body());
        assertThat(Json.mapper().readTree(wrongPassword.body()).get("error").get("code").asText())
                .isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void 토큰이_없으면_내_정보_조회가_401이다() throws Exception {
        var response = send("GET", "/api/v1/me", null, null);

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        assertThat(Json.mapper().readTree(response.body()).get("error").get("code").asText())
                .isEqualTo("UNAUTHORIZED");
    }

    @Test
    void 변조되거나_만료된_토큰은_401이다() throws Exception {
        String token =
                Json.mapper()
                        .readTree(login("a@example.com", "correct-horse-1").body())
                        .get("access_token")
                        .asText();
        int signatureStart = token.lastIndexOf('.') + 1;
        String tampered =
                token.substring(0, signatureStart)
                        + (token.charAt(signatureStart) == 'A' ? 'B' : 'A')
                        + token.substring(signatureStart + 1);
        var past =
                new JwtTokenService(
                        SECRET,
                        "scope1090",
                        900_000,
                        Clock.fixed(Instant.now().minusSeconds(3600), ZoneOffset.UTC));
        long id = jdbc.queryForObject("SELECT id FROM scope1090_auth.users", Long.class);
        String expired = past.issue(id, "USER").value();

        assertThat(send("GET", "/api/v1/me", null, "Bearer " + tampered).statusCode())
                .isEqualTo(401);
        assertThat(send("GET", "/api/v1/me", null, "Bearer " + expired).statusCode())
                .isEqualTo(401);
    }

    @Test
    void 삭제된_사용자의_토큰은_401이다() throws Exception {
        String token =
                Json.mapper()
                        .readTree(login("a@example.com", "correct-horse-1").body())
                        .get("access_token")
                        .asText();
        jdbc.execute("DELETE FROM scope1090_auth.users");

        assertThat(send("GET", "/api/v1/me", null, "Bearer " + token).statusCode()).isEqualTo(401);
    }

    @Test
    void 공개_엔드포인트는_잘못된_토큰이_있어도_막히지_않는다() throws Exception {
        var response = send("GET", "/api/v1/aircraft/search?q=a", null, "Bearer garbage");

        assertThat(response.statusCode()).isNotIn(401, 403);
    }

    private HttpResponse<String> login(String email, String password) throws Exception {
        return send(
                "POST",
                "/api/v1/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}",
                null);
    }

    private HttpResponse<String> send(String method, String path, String body, String authorization)
            throws Exception {
        var builder =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Content-Type", "application/json");
        if (authorization != null) {
            builder.header("Authorization", authorization);
        }
        builder.method(
                method,
                body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        return HttpClient.newHttpClient()
                .send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
