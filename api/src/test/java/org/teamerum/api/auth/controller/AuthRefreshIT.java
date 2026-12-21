package org.teamerum.api.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.teamerum.api.auth.repository.RefreshTokenRepository;
import org.teamerum.common.Json;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class AuthRefreshIT {

    private static final String SECRET = "integration-secret-integration-secret-12";
    private static final String SIGNUP =
            "{\"email\":\"a@example.com\",\"password\":\"correct-horse-1\",\"display_name\":\"이름\"}";
    private static final String LOGIN =
            "{\"email\":\"a@example.com\",\"password\":\"correct-horse-1\"}";
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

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
    @MockitoSpyBean RefreshTokenRepository refreshTokenRepository;

    @BeforeEach
    void seed() throws Exception {
        jdbc.execute("DELETE FROM scope1090_auth.users");
        assertThat(post("/api/v1/auth/signup", SIGNUP).statusCode()).isEqualTo(201);
    }

    @AfterEach
    void resetSpy() {
        Mockito.reset(refreshTokenRepository);
    }

    @Test
    void 로그인하면_리프레시_토큰을_받고_DB에는_해시만_저장된다() throws Exception {
        var tokens = login();

        String raw = tokens.get("refresh_token").asText();
        assertThat(raw).hasSize(43);
        assertThat(tokens.get("expires_in").asInt()).isEqualTo(900);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM scope1090_auth.refresh_tokens WHERE token_hash = ?",
                                Integer.class,
                                raw))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM scope1090_auth.refresh_tokens WHERE token_hash = ?",
                                Integer.class,
                                sha256(raw)))
                .isEqualTo(1);
    }

    @Test
    void 갱신하면_새_토큰_쌍을_받고_기존_토큰은_사용_처리되며_같은_가족을_유지한다() throws Exception {
        String first = login().get("refresh_token").asText();

        var response = refresh(first);

        assertThat(response.statusCode()).isEqualTo(200);
        var next = Json.mapper().readTree(response.body());
        String second = next.get("refresh_token").asText();
        assertThat(second).isNotEqualTo(first);
        assertThat(me(next.get("access_token").asText()).statusCode()).isEqualTo(200);
        var old = row(first);
        var fresh = row(second);
        assertThat(old.get("used_ms")).isNotNull();
        assertThat(old.get("revoked_ms")).isNull();
        assertThat(fresh.get("used_ms")).isNull();
        assertThat(fresh.get("family_id")).isEqualTo(old.get("family_id"));
        assertThat(refresh(second).statusCode()).isEqualTo(200);
    }

    @Test
    void 이미_사용한_토큰을_다시_쓰면_거부하고_같은_가족의_새_토큰도_폐기된다() throws Exception {
        String first = login().get("refresh_token").asText();
        String second = Json.mapper().readTree(refresh(first).body()).get("refresh_token").asText();

        var reuse = refresh(first);

        assertThat(reuse.statusCode()).isEqualTo(401);
        assertThat(code(reuse)).isEqualTo("INVALID_REFRESH_TOKEN");
        assertThat(refresh(second).statusCode()).isEqualTo(401);
        assertThat(row(second).get("revoked_ms")).isNotNull();
    }

    @Test
    void 다른_로그인_세션은_재사용_탐지의_영향을_받지_않는다() throws Exception {
        String sessionA = login().get("refresh_token").asText();
        String sessionB = login().get("refresh_token").asText();
        refresh(sessionA);

        assertThat(refresh(sessionA).statusCode()).isEqualTo(401);

        assertThat(refresh(sessionB).statusCode()).isEqualTo(200);
    }

    @Test
    void 만료된_토큰은_거부하고_사용_처리하지_않는다() throws Exception {
        String token = login().get("refresh_token").asText();
        jdbc.update(
                "UPDATE scope1090_auth.refresh_tokens SET expires_ms = 1 WHERE token_hash = ?",
                sha256(token));

        var response = refresh(token);

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(row(token).get("used_ms")).isNull();
    }

    @Test
    void 없는_토큰과_만료와_재사용과_폐기는_같은_응답이다() throws Exception {
        String unknown = refresh("no-such-token").body();

        String expiredToken = login().get("refresh_token").asText();
        jdbc.update(
                "UPDATE scope1090_auth.refresh_tokens SET expires_ms = 1 WHERE token_hash = ?",
                sha256(expiredToken));
        String expired = refresh(expiredToken).body();

        String usedToken = login().get("refresh_token").asText();
        refresh(usedToken);
        String reused = refresh(usedToken).body();

        String revokedToken = login().get("refresh_token").asText();
        logout(revokedToken);
        String revoked = refresh(revokedToken).body();

        assertThat(Json.mapper().readTree(unknown).get("error").get("code").asText())
                .isEqualTo("INVALID_REFRESH_TOKEN");
        assertThat(expired).isEqualTo(unknown);
        assertThat(reused).isEqualTo(unknown);
        assertThat(revoked).isEqualTo(unknown);
    }

    @Test
    void 본문이_비어_있거나_JSON이_아니면_거부한다() throws Exception {
        assertThat(post("/api/v1/auth/refresh", "{}").statusCode()).isEqualTo(401);
        assertThat(post("/api/v1/auth/refresh", "not-json").statusCode()).isEqualTo(400);
    }

    @Test
    void 로그아웃하면_204이고_그_세션의_토큰으로는_더_갱신할_수_없다() throws Exception {
        String first = login().get("refresh_token").asText();
        String second = Json.mapper().readTree(refresh(first).body()).get("refresh_token").asText();
        String otherSession = login().get("refresh_token").asText();

        assertThat(logout(second).statusCode()).isEqualTo(204);

        assertThat(refresh(second).statusCode()).isEqualTo(401);
        assertThat(refresh(otherSession).statusCode()).isEqualTo(200);
    }

    @Test
    void 없거나_이미_폐기된_토큰의_로그아웃도_204이다() throws Exception {
        String token = login().get("refresh_token").asText();

        assertThat(logout(token).statusCode()).isEqualTo(204);
        assertThat(logout(token).statusCode()).isEqualTo(204);
        assertThat(logout("no-such-token").statusCode()).isEqualTo(204);
        assertThat(post("/api/v1/auth/logout", "{}").statusCode()).isEqualTo(204);
    }

    @RepeatedTest(50)
    void 같은_토큰으로_동시에_갱신하면_한_요청만_성공하고_가족이_폐기된다() throws Exception {
        String token = login().get("refresh_token").asText();
        int requests = 32;

        List<CompletableFuture<HttpResponse<String>>> futures = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            futures.add(
                    CLIENT.sendAsync(refreshRequest(token), HttpResponse.BodyHandlers.ofString()));
        }
        List<HttpResponse<String>> responses = new ArrayList<>();
        for (var future : futures) {
            responses.add(future.get());
        }

        var statuses =
                responses.stream()
                        .map(r -> r.statusCode() + (r.statusCode() == 401 ? "" : " " + r.body()))
                        .toList();
        var succeeded = responses.stream().filter(r -> r.statusCode() == 200).toList();
        assertThat(succeeded).as("응답 상태: %s", statuses).hasSize(1);
        assertThat(responses.stream().filter(r -> r.statusCode() == 401).count())
                .as("응답 상태: %s", statuses)
                .isEqualTo(requests - 1);
        String winnerNext =
                Json.mapper().readTree(succeeded.get(0).body()).get("refresh_token").asText();
        assertThat(refresh(winnerNext).statusCode()).isEqualTo(401);
    }

    @Test
    void 새_토큰_저장에_실패하면_사용_처리도_되돌아간다() throws Exception {
        String token = login().get("refresh_token").asText();
        doThrow(new IllegalStateException("저장 실패"))
                .when(refreshTokenRepository)
                .insert(anyLong(), anyString(), anyString(), anyLong(), anyLong());

        var failed = refresh(token);

        assertThat(failed.statusCode()).isEqualTo(500);
        assertThat(row(token).get("used_ms")).isNull();
        Mockito.reset(refreshTokenRepository);
        assertThat(refresh(token).statusCode()).isEqualTo(200);
    }

    @Test
    void 사용자를_삭제하면_리프레시_토큰도_쓸_수_없다() throws Exception {
        String token = login().get("refresh_token").asText();

        jdbc.execute("DELETE FROM scope1090_auth.users");

        assertThat(refresh(token).statusCode()).isEqualTo(401);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM scope1090_auth.refresh_tokens",
                                Integer.class))
                .isZero();
    }

    private JsonNode login() throws Exception {
        var response = post("/api/v1/auth/login", LOGIN);
        assertThat(response.statusCode()).isEqualTo(200);
        return Json.mapper().readTree(response.body());
    }

    private HttpResponse<String> refresh(String token) throws Exception {
        return CLIENT.send(refreshRequest(token), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest refreshRequest(String token) {
        return request(
                "POST", "/api/v1/auth/refresh", "{\"refresh_token\":\"" + token + "\"}", null);
    }

    private HttpResponse<String> logout(String token) throws Exception {
        return post("/api/v1/auth/logout", "{\"refresh_token\":\"" + token + "\"}");
    }

    private HttpResponse<String> me(String accessToken) throws Exception {
        return CLIENT.send(
                request("GET", "/api/v1/me", null, "Bearer " + accessToken),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return CLIENT.send(request("POST", path, body, null), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String method, String path, String body, String authorization) {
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
        return builder.build();
    }

    private java.util.Map<String, Object> row(String rawToken) {
        return jdbc.queryForMap(
                "SELECT used_ms, revoked_ms, family_id FROM scope1090_auth.refresh_tokens WHERE token_hash = ?",
                sha256(rawToken));
    }

    private static String code(HttpResponse<String> response) throws Exception {
        return Json.mapper().readTree(response.body()).get("error").get("code").asText();
    }

    private static String sha256(String raw) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
