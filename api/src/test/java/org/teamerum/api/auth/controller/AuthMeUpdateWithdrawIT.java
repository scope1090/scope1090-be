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
import tools.jackson.databind.JsonNode;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class AuthMeUpdateWithdrawIT {

    private static final String SECRET = "integration-secret-integration-secret-12";
    private static final String PASSWORD = "correct-horse-1";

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
    JsonNode tokens;

    @BeforeEach
    void seed() throws Exception {
        jdbc.execute("DELETE FROM scope1090_auth.users");
        email = "user-" + UUID.randomUUID() + "@example.com";
        assertThat(send("POST", "/api/v1/auth/signup", null, signupBody(email)).statusCode())
                .isEqualTo(201);
        tokens = Json.mapper().readTree(login(email, PASSWORD).body());
    }

    @Test
    void 표시_이름을_수정하면_me와_같은_사용자_객체를_돌려준다() throws Exception {
        var response = patch("{\"display_name\":\"  새 이름  \"}");

        assertThat(response.statusCode()).isEqualTo(200);
        var body = Json.mapper().readTree(response.body());
        assertThat(body.get("display_name").asText()).isEqualTo("새 이름");
        assertThat(body.get("email").asText()).isEqualTo(email);
        assertThat(body.get("role").asText()).isEqualTo("USER");
        var me = send("GET", "/api/v1/me", accessToken(), null);
        assertThat(Json.mapper().readTree(me.body())).isEqualTo(body);
    }

    @Test
    void 이메일과_역할을_보내도_반영하지_않는다() throws Exception {
        var response =
                patch(
                        "{\"display_name\":\"새 이름\",\"email\":\"hacker@example.com\","
                                + "\"role\":\"ADMIN\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        var body = Json.mapper().readTree(response.body());
        assertThat(body.get("email").asText()).isEqualTo(email);
        assertThat(body.get("role").asText()).isEqualTo("USER");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT role FROM scope1090_auth.users WHERE email = ?",
                                String.class,
                                email))
                .isEqualTo("USER");
    }

    @Test
    void 표시_이름이_비어_있거나_공백만이거나_51자면_400이고_바뀌지_않는다() throws Exception {
        for (String bad : new String[] {"\"\"", "\"   \"", "\"" + "a".repeat(51) + "\"", "null"}) {
            var response = patch("{\"display_name\":" + bad + "}");

            assertThat(response.statusCode()).isEqualTo(400);
            var error = Json.mapper().readTree(response.body()).get("error");
            assertThat(error.get("code").asText()).isEqualTo("INVALID_PARAMETER");
            assertThat(error.get("details").get("param").asText()).isEqualTo("display_name");
        }
        assertThat(displayName()).isEqualTo("정소현");
    }

    @Test
    void 토큰_없이_수정과_탈퇴를_요청하면_401_UNAUTHORIZED다() throws Exception {
        var patch = send("PATCH", "/api/v1/me", null, "{\"display_name\":\"x\"}");
        var delete = send("DELETE", "/api/v1/me", null, "{\"password\":\"" + PASSWORD + "\"}");

        assertThat(patch.statusCode()).isEqualTo(401);
        assertThat(delete.statusCode()).isEqualTo(401);
        assertThat(code(patch)).isEqualTo("UNAUTHORIZED");
        assertThat(code(delete)).isEqualTo("UNAUTHORIZED");
    }

    @Test
    void 비밀번호가_틀리면_401_INVALID_CREDENTIALS이고_계정은_남는다() throws Exception {
        var response = withdraw("wrong-password-1");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(code(response)).isEqualTo("INVALID_CREDENTIALS");
        assertThat(userCount()).isEqualTo(1);
    }

    @Test
    void 탈퇴하면_204이고_사용자와_리프레시_토큰과_사용량이_함께_지워진다() throws Exception {
        long userId =
                jdbc.queryForObject(
                        "SELECT id FROM scope1090_auth.users WHERE email = ?", Long.class, email);
        jdbc.update(
                "INSERT INTO scope1090_auth.agent_usage (user_id, usage_day, call_count) "
                        + "VALUES (?, CURRENT_DATE, 1)",
                userId);
        assertThat(count("refresh_tokens", userId)).isPositive();

        var response = withdraw(PASSWORD);

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(userCount()).isZero();
        assertThat(count("refresh_tokens", userId)).isZero();
        assertThat(count("agent_usage", userId)).isZero();
    }

    @Test
    void 탈퇴_뒤에는_로그인_갱신_me가_실패하고_같은_이메일로_재가입할_수_있다() throws Exception {
        String refresh = tokens.get("refresh_token").asText();
        assertThat(withdraw(PASSWORD).statusCode()).isEqualTo(204);

        var login = login(email, PASSWORD);
        var refreshed =
                send(
                        "POST",
                        "/api/v1/auth/refresh",
                        null,
                        "{\"refresh_token\":\"" + refresh + "\"}");
        var me = send("GET", "/api/v1/me", accessToken(), null);

        assertThat(login.statusCode()).isEqualTo(401);
        assertThat(code(login)).isEqualTo("INVALID_CREDENTIALS");
        assertThat(refreshed.statusCode()).isEqualTo(401);
        assertThat(code(refreshed)).isEqualTo("INVALID_REFRESH_TOKEN");
        assertThat(me.statusCode()).isEqualTo(401);
        assertThat(code(me)).isEqualTo("UNAUTHORIZED");
        assertThat(send("POST", "/api/v1/auth/signup", null, signupBody(email)).statusCode())
                .isEqualTo(201);
    }

    @Test
    void 탈퇴한_사용자의_액세스_토큰으로_다시_탈퇴하거나_수정하면_401이다() throws Exception {
        assertThat(withdraw(PASSWORD).statusCode()).isEqualTo(204);

        assertThat(withdraw(PASSWORD).statusCode()).isEqualTo(401);
        assertThat(patch("{\"display_name\":\"x\"}").statusCode()).isEqualTo(401);
    }

    @Test
    void 탈퇴_요청도_로그인과_같은_한도로_세고_넘으면_429이고_계정은_남는다() throws Exception {
        for (int i = 0; i < 2; i++) {
            assertThat(withdraw("wrong-password-1").statusCode()).isEqualTo(401);
        }

        var blocked = withdraw(PASSWORD);

        assertThat(blocked.statusCode()).isEqualTo(429);
        assertThat(code(blocked)).isEqualTo("RATE_LIMITED");
        assertThat(userCount()).isEqualTo(1);
    }

    @Test
    void 비밀번호_본문이_없으면_400이다() throws Exception {
        var response = send("DELETE", "/api/v1/me", accessToken(), null);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(userCount()).isEqualTo(1);
    }

    private String accessToken() {
        return tokens.get("access_token").asText();
    }

    private String displayName() {
        return jdbc.queryForObject(
                "SELECT display_name FROM scope1090_auth.users WHERE email = ?",
                String.class,
                email);
    }

    private int userCount() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM scope1090_auth.users WHERE email = ?", Integer.class, email);
    }

    private int count(String table, long userId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM scope1090_auth." + table + " WHERE user_id = ?",
                Integer.class,
                userId);
    }

    private String code(HttpResponse<String> response) throws Exception {
        return Json.mapper().readTree(response.body()).get("error").get("code").asText();
    }

    private static String signupBody(String email) {
        return "{\"email\":\""
                + email
                + "\",\"password\":\""
                + PASSWORD
                + "\",\"display_name\":\"정소현\"}";
    }

    private HttpResponse<String> login(String email, String password) throws Exception {
        return send(
                "POST",
                "/api/v1/auth/login",
                null,
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private HttpResponse<String> patch(String body) throws Exception {
        return send("PATCH", "/api/v1/me", accessToken(), body);
    }

    private HttpResponse<String> withdraw(String password) throws Exception {
        return send("DELETE", "/api/v1/me", accessToken(), "{\"password\":\"" + password + "\"}");
    }

    private HttpResponse<String> send(String method, String path, String token, String body)
            throws Exception {
        var builder =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Content-Type", "application/json")
                        .method(
                                method,
                                body == null
                                        ? HttpRequest.BodyPublishers.noBody()
                                        : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return HttpClient.newHttpClient()
                .send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
