package org.teamerum.api.watch.controller;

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
class WatchItemIT {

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
        registry.add("auth.login-limit-per-minute", () -> "100");
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    String tokenA;
    String tokenB;
    long idA;

    @BeforeEach
    void seed() throws Exception {
        jdbc.execute("DELETE FROM scope1090_auth.users");
        tokenA = signupAndLogin("a-" + UUID.randomUUID() + "@example.com", "에이");
        tokenB = signupAndLogin("b-" + UUID.randomUUID() + "@example.com", "비");
        idA = userId("에이");
    }

    @Test
    void 추가하면_201과_정규화된_항목을_돌려준다() throws Exception {
        var response = add(tokenA, "{\"icao24\":\" 71BE1C \",\"memo\":\"  자주 지나감  \"}");

        assertThat(response.statusCode()).isEqualTo(201);
        var body = json(response);
        assertThat(body.get("icao24").asText()).isEqualTo("71be1c");
        assertThat(body.get("memo").asText()).isEqualTo("자주 지나감");
        assertThat(body.get("mine").asBoolean()).isTrue();
        assertThat(body.get("author").get("id").asLong()).isEqualTo(idA);
        assertThat(body.get("author").get("display_name").asText()).isEqualTo("에이");
        assertThat(body.get("created_ms").asLong()).isPositive();
        assertThat(body.get("updated_ms").asLong()).isEqualTo(body.get("created_ms").asLong());
    }

    @Test
    void 메모_없이도_추가할_수_있다() throws Exception {
        var response = add(tokenA, "{\"icao24\":\"71be1c\"}");

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(json(response).has("memo")).isFalse();
    }

    @Test
    void 같은_항공기를_다시_담으면_409_ALREADY_WATCHED다() throws Exception {
        add(tokenA, "{\"icao24\":\"71be1c\"}");

        var response = add(tokenA, "{\"icao24\":\"71BE1C\"}");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(code(response)).isEqualTo("ALREADY_WATCHED");
    }

    @Test
    void 다른_회원은_같은_항공기를_담을_수_있다() throws Exception {
        add(tokenA, "{\"icao24\":\"71be1c\"}");

        assertThat(add(tokenB, "{\"icao24\":\"71be1c\"}").statusCode()).isEqualTo(201);
    }

    @Test
    void 사용자당_100개를_넘으면_409_WATCH_LIMIT_EXCEEDED다() throws Exception {
        for (int i = 0; i < 100; i++) {
            jdbc.update(
                    "INSERT INTO scope1090_auth.watch_items (user_id, icao24, created_ms, updated_ms)"
                            + " VALUES (?, ?, 1, 1)",
                    idA,
                    String.format("%06x", i));
        }

        var response = add(tokenA, "{\"icao24\":\"ffffff\"}");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(code(response)).isEqualTo("WATCH_LIMIT_EXCEEDED");
    }

    @Test
    void 잘못된_입력은_400_INVALID_PARAMETER다() throws Exception {
        assertInvalid(add(tokenA, "{\"icao24\":\"zzzzzz\"}"), "icao24");
        assertInvalid(add(tokenA, "{\"icao24\":\"abc\"}"), "icao24");
        assertInvalid(add(tokenA, "{\"memo\":\"x\"}"), "icao24");
        assertInvalid(
                add(tokenA, "{\"icao24\":\"71be1c\",\"memo\":\"" + "가".repeat(501) + "\"}"),
                "memo");
        assertInvalid(add(tokenA, "not json"), "body");
        assertThat(count()).isZero();
    }

    @Test
    void 메모_500자는_허용한다() throws Exception {
        var response = add(tokenA, "{\"icao24\":\"71be1c\",\"memo\":\"" + "가".repeat(500) + "\"}");

        assertThat(response.statusCode()).isEqualTo(201);
    }

    @Test
    void 전체_목록에서_다른_회원의_항목은_메모_없이_보인다() throws Exception {
        add(tokenA, "{\"icao24\":\"71be1c\",\"memo\":\"비밀 메모\"}");

        var items = json(send("GET", "/api/v1/watch-items", tokenB, null)).get("items");

        assertThat(items).hasSize(1);
        var item = items.get(0);
        assertThat(item.get("icao24").asText()).isEqualTo("71be1c");
        assertThat(item.get("author").get("display_name").asText()).isEqualTo("에이");
        assertThat(item.get("mine").asBoolean()).isFalse();
        assertThat(item.has("memo")).isFalse();
    }

    @Test
    void 본인_항목에는_메모와_mine이_있다() throws Exception {
        add(tokenA, "{\"icao24\":\"71be1c\",\"memo\":\"내 메모\"}");

        var item = json(send("GET", "/api/v1/watch-items", tokenA, null)).get("items").get(0);

        assertThat(item.get("memo").asText()).isEqualTo("내 메모");
        assertThat(item.get("mine").asBoolean()).isTrue();
    }

    @Test
    void mine_true면_내_항목만_돌려준다() throws Exception {
        add(tokenA, "{\"icao24\":\"000001\"}");
        add(tokenB, "{\"icao24\":\"000002\"}");

        var body = json(send("GET", "/api/v1/watch-items?mine=true", tokenA, null));

        assertThat(body.get("count").asInt()).isEqualTo(1);
        assertThat(body.get("items").get(0).get("icao24").asText()).isEqualTo("000001");
    }

    @Test
    void 목록은_최근_수정순이고_limit_offset으로_나눈다() throws Exception {
        insert(idA, "000001", 100);
        insert(idA, "000002", 300);
        insert(idA, "000003", 200);

        var all = json(send("GET", "/api/v1/watch-items", tokenA, null)).get("items");
        assertThat(all)
                .extracting(n -> n.get("icao24").asText())
                .containsExactly("000002", "000003", "000001");

        var page = json(send("GET", "/api/v1/watch-items?limit=1&offset=1", tokenA, null));
        assertThat(page.get("count").asInt()).isEqualTo(1);
        assertThat(page.get("items").get(0).get("icao24").asText()).isEqualTo("000003");
    }

    @Test
    void 페이징_범위를_벗어나면_400이다() throws Exception {
        assertInvalid(send("GET", "/api/v1/watch-items?limit=0", tokenA, null), "limit");
        assertInvalid(send("GET", "/api/v1/watch-items?limit=101", tokenA, null), "limit");
        assertInvalid(send("GET", "/api/v1/watch-items?limit=abc", tokenA, null), "limit");
        assertInvalid(send("GET", "/api/v1/watch-items?offset=-1", tokenA, null), "offset");
        assertInvalid(send("GET", "/api/v1/watch-items?mine=maybe", tokenA, null), "mine");
    }

    @Test
    void 상세를_조회한다() throws Exception {
        long id = json(add(tokenA, "{\"icao24\":\"71be1c\",\"memo\":\"m\"}")).get("id").asLong();

        var mine = json(send("GET", "/api/v1/watch-items/" + id, tokenA, null));
        var others = json(send("GET", "/api/v1/watch-items/" + id, tokenB, null));

        assertThat(mine.get("memo").asText()).isEqualTo("m");
        assertThat(others.has("memo")).isFalse();
        assertThat(others.get("mine").asBoolean()).isFalse();
    }

    @Test
    void 없는_항목은_404_NOT_FOUND다() throws Exception {
        assertNotFound(send("GET", "/api/v1/watch-items/999999", tokenA, null));
        assertNotFound(send("PATCH", "/api/v1/watch-items/999999", tokenA, "{\"memo\":\"x\"}"));
        assertNotFound(send("DELETE", "/api/v1/watch-items/999999", tokenA, null));
    }

    @Test
    void 메모를_수정하면_updated_ms가_바뀌고_icao24는_그대로다() throws Exception {
        long id = json(add(tokenA, "{\"icao24\":\"71be1c\",\"memo\":\"전\"}")).get("id").asLong();
        jdbc.update("UPDATE scope1090_auth.watch_items SET updated_ms = 1 WHERE id = ?", id);

        var response =
                send(
                        "PATCH",
                        "/api/v1/watch-items/" + id,
                        tokenA,
                        "{\"memo\":\" 후 \",\"icao24\":\"ffffff\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        var body = json(response);
        assertThat(body.get("memo").asText()).isEqualTo("후");
        assertThat(body.get("icao24").asText()).isEqualTo("71be1c");
        assertThat(body.get("updated_ms").asLong()).isGreaterThan(1);
    }

    @Test
    void 메모를_null로_수정하면_메모가_지워진다() throws Exception {
        long id = json(add(tokenA, "{\"icao24\":\"71be1c\",\"memo\":\"전\"}")).get("id").asLong();

        var response = send("PATCH", "/api/v1/watch-items/" + id, tokenA, "{\"memo\":null}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json(response).has("memo")).isFalse();
    }

    @Test
    void 남의_항목은_수정과_삭제가_403이고_그대로_남는다() throws Exception {
        long id = json(add(tokenA, "{\"icao24\":\"71be1c\",\"memo\":\"전\"}")).get("id").asLong();

        var patch = send("PATCH", "/api/v1/watch-items/" + id, tokenB, "{\"memo\":\"x\"}");
        var delete = send("DELETE", "/api/v1/watch-items/" + id, tokenB, null);

        assertThat(patch.statusCode()).isEqualTo(403);
        assertThat(code(patch)).isEqualTo("FORBIDDEN");
        assertThat(delete.statusCode()).isEqualTo(403);
        assertThat(code(delete)).isEqualTo("FORBIDDEN");
        assertThat(memoOf(id)).isEqualTo("전");
    }

    @Test
    void 삭제하면_204이고_목록과_상세에서_사라진다() throws Exception {
        long id = json(add(tokenA, "{\"icao24\":\"71be1c\"}")).get("id").asLong();

        var delete = send("DELETE", "/api/v1/watch-items/" + id, tokenA, null);

        assertThat(delete.statusCode()).isEqualTo(204);
        assertThat(json(send("GET", "/api/v1/watch-items", tokenA, null)).get("count").asInt())
                .isZero();
        assertNotFound(send("GET", "/api/v1/watch-items/" + id, tokenA, null));
    }

    @Test
    void 토큰이_없으면_401이다() throws Exception {
        var response = send("GET", "/api/v1/watch-items", null, null);

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(code(response)).isEqualTo("UNAUTHORIZED");
    }

    @Test
    void 탈퇴한_사용자의_토큰은_모든_요청이_401이고_500이_아니다() throws Exception {
        jdbc.update("DELETE FROM scope1090_auth.users WHERE id = ?", idA);

        var add = add(tokenA, "{\"icao24\":\"71be1c\"}");
        var list = send("GET", "/api/v1/watch-items", tokenA, null);
        var patch = send("PATCH", "/api/v1/watch-items/1", tokenA, "{\"memo\":\"x\"}");
        var delete = send("DELETE", "/api/v1/watch-items/1", tokenA, null);

        for (var response : new HttpResponse<?>[] {add, list, patch, delete}) {
            assertThat(response.statusCode()).isEqualTo(401);
        }
        assertThat(code(add)).isEqualTo("UNAUTHORIZED");
    }

    @Test
    void 회원이_탈퇴하면_항목도_함께_삭제된다() throws Exception {
        add(tokenA, "{\"icao24\":\"000001\"}");
        add(tokenB, "{\"icao24\":\"000002\"}");

        var withdraw = send("DELETE", "/api/v1/me", tokenA, "{\"password\":\"" + PASSWORD + "\"}");

        assertThat(withdraw.statusCode()).isEqualTo(204);
        assertThat(count()).isEqualTo(1);
    }

    private void assertInvalid(HttpResponse<String> response, String param) throws Exception {
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(code(response)).isEqualTo("INVALID_PARAMETER");
        assertThat(json(response).get("error").get("details").get("param").asText())
                .isEqualTo(param);
    }

    private void assertNotFound(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(code(response)).isEqualTo("NOT_FOUND");
    }

    private void insert(long userId, String icao24, long updatedMs) {
        jdbc.update(
                "INSERT INTO scope1090_auth.watch_items (user_id, icao24, created_ms, updated_ms)"
                        + " VALUES (?, ?, ?, ?)",
                userId,
                icao24,
                updatedMs,
                updatedMs);
    }

    private int count() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM scope1090_auth.watch_items", Integer.class);
    }

    private String memoOf(long id) {
        return jdbc.queryForObject(
                "SELECT memo FROM scope1090_auth.watch_items WHERE id = ?", String.class, id);
    }

    private long userId(String displayName) {
        return jdbc.queryForObject(
                "SELECT id FROM scope1090_auth.users WHERE display_name = ?",
                Long.class,
                displayName);
    }

    private String signupAndLogin(String email, String displayName) throws Exception {
        var signup =
                send(
                        "POST",
                        "/api/v1/auth/signup",
                        null,
                        "{\"email\":\""
                                + email
                                + "\",\"password\":\""
                                + PASSWORD
                                + "\",\"display_name\":\""
                                + displayName
                                + "\"}");
        assertThat(signup.statusCode()).isEqualTo(201);
        var login =
                send(
                        "POST",
                        "/api/v1/auth/login",
                        null,
                        "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
        return json(login).get("access_token").asText();
    }

    private HttpResponse<String> add(String token, String body) throws Exception {
        return send("POST", "/api/v1/watch-items", token, body);
    }

    private JsonNode json(HttpResponse<String> response) throws Exception {
        return Json.mapper().readTree(response.body());
    }

    private String code(HttpResponse<String> response) throws Exception {
        return json(response).get("error").get("code").asText();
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
