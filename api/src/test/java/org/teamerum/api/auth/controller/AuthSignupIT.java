package org.teamerum.api.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
class AuthSignupIT {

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
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.execute("DELETE FROM scope1090_auth.users");
    }

    @Test
    void 가입하면_201과_사용자_정보를_돌려주고_해시만_저장한다() throws Exception {
        var response =
                post(
                        "{\"email\":\"Jeong@Example.com\",\"password\":\"correct-horse-1\","
                                + "\"display_name\":\"정소현\"}");

        assertThat(response.statusCode()).isEqualTo(201);
        var body = Json.mapper().readTree(response.body());
        assertThat(body.get("id").asLong()).isPositive();
        assertThat(body.get("email").asText()).isEqualTo("jeong@example.com");
        assertThat(body.get("display_name").asText()).isEqualTo("정소현");
        assertThat(body.get("role").asText()).isEqualTo("USER");
        assertThat(response.body()).doesNotContain("correct-horse-1").doesNotContain("password");

        var row = jdbc.queryForMap("SELECT * FROM scope1090_auth.users");
        assertThat(row.get("email")).isEqualTo("jeong@example.com");
        assertThat((String) row.get("password_hash"))
                .startsWith("$2")
                .isNotEqualTo("correct-horse-1");
        assertThat(row.get("role")).isEqualTo("USER");
    }

    @Test
    void 같은_이메일로_다시_가입하면_409를_돌려준다() throws Exception {
        String request =
                "{\"email\":\"a@example.com\",\"password\":\"correct-horse-1\","
                        + "\"display_name\":\"이름\"}";
        post(request);

        var response =
                post(
                        "{\"email\":\"A@EXAMPLE.com\",\"password\":\"another-pass-2\","
                                + "\"display_name\":\"다른이름\"}");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(Json.mapper().readTree(response.body()).get("error").get("code").asText())
                .isEqualTo("EMAIL_ALREADY_EXISTS");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scope1090_auth.users", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void 짧은_비밀번호는_400과_param을_돌려준다() throws Exception {
        var response =
                post(
                        "{\"email\":\"a@example.com\",\"password\":\"short\",\"display_name\":\"이름\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        var error = Json.mapper().readTree(response.body()).get("error");
        assertThat(error.get("code").asText()).isEqualTo("INVALID_PARAMETER");
        assertThat(error.get("details").get("param").asText()).isEqualTo("password");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scope1090_auth.users", Integer.class))
                .isZero();
    }

    @Test
    void 본문이_JSON이_아니면_400을_돌려준다() throws Exception {
        var response = post("not-json");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(Json.mapper().readTree(response.body()).get("error").get("code").asText())
                .isEqualTo("INVALID_PARAMETER");
    }

    private HttpResponse<String> post(String body) throws Exception {
        var request =
                HttpRequest.newBuilder(
                                URI.create("http://127.0.0.1:" + port + "/api/v1/auth/signup"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
