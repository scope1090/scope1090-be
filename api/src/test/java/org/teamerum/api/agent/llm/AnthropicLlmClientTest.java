package org.teamerum.api.agent.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.teamerum.common.Json;

class AnthropicLlmClientTest {

    private HttpServer server;
    private final AtomicReference<String> body = new AtomicReference<>();
    private final AtomicReference<com.sun.net.httpserver.Headers> headers = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String responseBody = "{}";
    private volatile long delayMs = 0;

    @BeforeEach
    void 서버를_시작한다() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    body.set(
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8));
                    headers.set(exchange.getRequestHeaders());
                    path.set(exchange.getRequestURI().getPath());
                    try {
                        Thread.sleep(delayMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("content-type", "application/json");
                    exchange.sendResponseHeaders(status, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });
        server.start();
    }

    @AfterEach
    void 서버를_종료한다() {
        server.stop(0);
    }

    private AnthropicLlmClient client(Duration timeout) {
        return new AnthropicLlmClient(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/",
                "test-key",
                "test-model",
                timeout);
    }

    private AnthropicLlmClient client() {
        return client(Duration.ofSeconds(5));
    }

    private static LlmRequest request(List<LlmMessage> messages, List<ToolDefinition> tools) {
        return new LlmRequest("시스템 프롬프트", messages, tools, 1024);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sentBody() {
        return Json.fromJson(body.get(), Map.class);
    }

    @Test
    void 요청은_messages_엔드포인트로_필수_헤더와_함께_전송된다() {
        responseBody =
                "{\"content\":[{\"type\":\"text\",\"text\":\"안녕\"}],"
                        + "\"stop_reason\":\"end_turn\","
                        + "\"usage\":{\"input_tokens\":10,\"output_tokens\":5}}";

        client().complete(request(List.of(LlmMessage.user("질문")), List.of()));

        assertThat(path.get()).isEqualTo("/v1/messages");
        assertThat(headers.get().getFirst("x-api-key")).isEqualTo("test-key");
        assertThat(headers.get().getFirst("anthropic-version")).isEqualTo("2023-06-01");
        assertThat(headers.get().getFirst("content-type")).isEqualTo("application/json");
    }

    @Test
    @SuppressWarnings("unchecked")
    void 요청_본문에_모델_시스템_메시지_토큰_상한이_담긴다() {
        responseBody = "{\"content\":[],\"stop_reason\":\"end_turn\"}";

        client().complete(request(List.of(LlmMessage.user("질문")), List.of()));

        Map<String, Object> sent = sentBody();
        assertThat(sent.get("model")).isEqualTo("test-model");
        assertThat(sent.get("max_tokens")).isEqualTo(1024);
        assertThat(sent.get("system")).isEqualTo("시스템 프롬프트");
        assertThat(sent).doesNotContainKey("tools");
        List<Map<String, Object>> messages = (List<Map<String, Object>>) sent.get("messages");
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).get("role")).isEqualTo("user");
        assertThat((List<Map<String, Object>>) messages.get(0).get("content"))
                .containsExactly(Map.of("type", "text", "text", "질문"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 도구_정의는_input_schema_키로_전송된다() {
        responseBody = "{\"content\":[],\"stop_reason\":\"end_turn\"}";
        ToolDefinition tool =
                new ToolDefinition(
                        "get_events",
                        "이벤트 조회",
                        Map.of("type", "object", "properties", Map.of(), "required", List.of()));

        client().complete(request(List.of(LlmMessage.user("q")), List.of(tool)));

        List<Map<String, Object>> tools = (List<Map<String, Object>>) sentBody().get("tools");
        assertThat(tools).hasSize(1);
        assertThat(tools.get(0).get("name")).isEqualTo("get_events");
        assertThat(tools.get(0).get("description")).isEqualTo("이벤트 조회");
        assertThat(((Map<String, Object>) tools.get(0).get("input_schema")).get("type"))
                .isEqualTo("object");
    }

    @Test
    @SuppressWarnings("unchecked")
    void 도구_사용과_도구_결과_블록이_API_형식으로_변환된다() {
        responseBody = "{\"content\":[],\"stop_reason\":\"end_turn\"}";
        List<LlmMessage> messages =
                List.of(
                        LlmMessage.user("질문"),
                        LlmMessage.assistant(
                                List.of(
                                        new ContentBlock.ToolUse(
                                                "toolu_1", "search_aircraft", Map.of("q", "KAL")))),
                        LlmMessage.toolResults(
                                List.of(new ContentBlock.ToolResultBlock("toolu_1", "결과"))));

        client().complete(request(messages, List.of()));

        List<Map<String, Object>> sent = (List<Map<String, Object>>) sentBody().get("messages");
        assertThat(sent.get(1).get("role")).isEqualTo("assistant");
        assertThat((List<Map<String, Object>>) sent.get(1).get("content"))
                .containsExactly(
                        Map.of(
                                "type",
                                "tool_use",
                                "id",
                                "toolu_1",
                                "name",
                                "search_aircraft",
                                "input",
                                Map.of("q", "KAL")));
        assertThat(sent.get(2).get("role")).isEqualTo("user");
        assertThat((List<Map<String, Object>>) sent.get(2).get("content"))
                .containsExactly(
                        Map.of("type", "tool_result", "tool_use_id", "toolu_1", "content", "결과"));
    }

    @Test
    void 텍스트_응답과_사용량이_변환된다() {
        responseBody =
                "{\"content\":[{\"type\":\"text\",\"text\":\"답변입니다\"}],"
                        + "\"stop_reason\":\"end_turn\","
                        + "\"usage\":{\"input_tokens\":120,\"output_tokens\":30}}";

        LlmResponse response = client().complete(request(List.of(LlmMessage.user("q")), List.of()));

        assertThat(response.text()).isEqualTo("답변입니다");
        assertThat(response.stopReason()).isEqualTo(StopReason.END_TURN);
        assertThat(response.usage()).isEqualTo(new Usage(120, 30));
        assertThat(response.toolUses()).isEmpty();
    }

    @Test
    void tool_use_응답이_도구_호출로_변환된다() {
        responseBody =
                "{\"content\":[{\"type\":\"text\",\"text\":\"조회합니다\"},"
                        + "{\"type\":\"tool_use\",\"id\":\"toolu_9\",\"name\":\"get_events\","
                        + "\"input\":{\"airport\":\"RKSI\",\"window_min\":60}}],"
                        + "\"stop_reason\":\"tool_use\","
                        + "\"usage\":{\"input_tokens\":1,\"output_tokens\":2}}";

        LlmResponse response = client().complete(request(List.of(LlmMessage.user("q")), List.of()));

        assertThat(response.stopReason()).isEqualTo(StopReason.TOOL_USE);
        assertThat(response.toolUses()).hasSize(1);
        ContentBlock.ToolUse use = response.toolUses().get(0);
        assertThat(use.id()).isEqualTo("toolu_9");
        assertThat(use.name()).isEqualTo("get_events");
        assertThat(use.input()).containsEntry("airport", "RKSI").containsEntry("window_min", 60);
    }

    @Test
    void 알_수_없는_블록은_Raw로_보존되어_그대로_되돌려_보낸다() {
        responseBody =
                "{\"content\":[{\"type\":\"thinking\",\"thinking\":\"\",\"signature\":\"sig\"},"
                        + "{\"type\":\"text\",\"text\":\"답\"}],"
                        + "\"stop_reason\":\"end_turn\"}";

        LlmResponse response = client().complete(request(List.of(LlmMessage.user("q")), List.of()));

        assertThat(response.content().get(0))
                .isEqualTo(
                        new ContentBlock.Raw(
                                Map.of("type", "thinking", "thinking", "", "signature", "sig")));
        assertThat(response.text()).isEqualTo("답");

        responseBody = "{\"content\":[],\"stop_reason\":\"end_turn\"}";
        client().complete(
                        request(
                                List.of(
                                        LlmMessage.user("q"),
                                        LlmMessage.assistant(response.content())),
                                List.of()));
        assertThat(body.get()).contains("\"signature\":\"sig\"");
    }

    @Test
    void stop_reason_매핑() {
        assertThat(stopReasonOf("max_tokens")).isEqualTo(StopReason.MAX_TOKENS);
        assertThat(stopReasonOf("tool_use")).isEqualTo(StopReason.TOOL_USE);
        assertThat(stopReasonOf("refusal")).isEqualTo(StopReason.OTHER);
        assertThat(stopReasonOf("stop_sequence")).isEqualTo(StopReason.OTHER);
    }

    private StopReason stopReasonOf(String reason) {
        responseBody = "{\"content\":[],\"stop_reason\":\"" + reason + "\"}";
        return client().complete(request(List.of(LlmMessage.user("q")), List.of())).stopReason();
    }

    @Test
    void usage가_없으면_0으로_처리한다() {
        responseBody = "{\"content\":[],\"stop_reason\":\"end_turn\"}";

        LlmResponse response = client().complete(request(List.of(LlmMessage.user("q")), List.of()));

        assertThat(response.usage()).isEqualTo(new Usage(0, 0));
    }

    @Test
    void HTTP_오류는_상태_코드와_오류_메시지를_담은_예외가_된다() {
        status = 429;
        responseBody =
                "{\"type\":\"error\",\"error\":{\"type\":\"rate_limit_error\","
                        + "\"message\":\"too many\"}}";

        assertThatThrownBy(
                        () -> client().complete(request(List.of(LlmMessage.user("q")), List.of())))
                .isInstanceOfSatisfying(
                        LlmClientException.class,
                        e -> {
                            assertThat(e.statusCode()).isEqualTo(429);
                            assertThat(e.getMessage())
                                    .contains("429")
                                    .contains("rate_limit_error")
                                    .contains("too many");
                        });
    }

    @Test
    void 오류_본문이_JSON이_아니어도_상태_코드로_예외가_된다() {
        status = 502;
        responseBody = "bad gateway";

        assertThatThrownBy(
                        () -> client().complete(request(List.of(LlmMessage.user("q")), List.of())))
                .isInstanceOfSatisfying(
                        LlmClientException.class, e -> assertThat(e.statusCode()).isEqualTo(502));
    }

    @Test
    void 응답이_JSON이_아니면_예외가_된다() {
        responseBody = "not json";

        assertThatThrownBy(
                        () -> client().complete(request(List.of(LlmMessage.user("q")), List.of())))
                .isInstanceOf(LlmClientException.class);
    }

    @Test
    void content가_없는_응답은_예외가_된다() {
        responseBody = "{\"stop_reason\":\"end_turn\"}";

        assertThatThrownBy(
                        () -> client().complete(request(List.of(LlmMessage.user("q")), List.of())))
                .isInstanceOf(LlmClientException.class);
    }

    @Test
    void 응답이_타임아웃보다_늦으면_예외가_된다() {
        delayMs = 600;
        responseBody = "{\"content\":[],\"stop_reason\":\"end_turn\"}";

        assertThatThrownBy(() ->
                        client(Duration.ofMillis(200))
                                .complete(request(List.of(LlmMessage.user("q")), List.of())))
                .isInstanceOf(LlmClientException.class);
    }
}
