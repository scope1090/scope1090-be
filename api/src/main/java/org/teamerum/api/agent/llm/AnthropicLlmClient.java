package org.teamerum.api.agent.llm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.teamerum.common.Json;

public class AnthropicLlmClient implements LlmClient {

    public static final String DEFAULT_BASE_URL = "https://api.anthropic.com";
    static final String API_VERSION = "2023-06-01";

    private final HttpClient http;
    private final URI endpoint;
    private final String apiKey;
    private final String model;
    private final Duration timeout;

    public AnthropicLlmClient(String baseUrl, String apiKey, String model, Duration timeout) {
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
        this.endpoint = URI.create(stripTrailingSlash(baseUrl) + "/v1/messages");
        this.apiKey = apiKey;
        this.model = model;
        this.timeout = timeout;
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        String body = Json.toJson(toBody(request));
        HttpRequest httpRequest =
                HttpRequest.newBuilder(endpoint)
                        .timeout(timeout)
                        .header("x-api-key", apiKey)
                        .header("anthropic-version", API_VERSION)
                        .header("content-type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
        HttpResponse<String> response;
        try {
            response = http.send(httpRequest, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new LlmClientException("LLM 호출 실패: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmClientException("LLM 호출 중단", e);
        }
        if (response.statusCode() / 100 != 2) {
            throw new LlmClientException(errorMessage(response), response.statusCode());
        }
        return parse(response.body());
    }

    private Map<String, Object> toBody(LlmRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("max_tokens", request.maxTokens());
        if (request.system() != null && !request.system().isBlank()) {
            body.put("system", request.system());
        }
        List<Object> messages = new ArrayList<>();
        for (LlmMessage message : request.messages()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("role", message.role() == LlmMessage.Role.USER ? "user" : "assistant");
            m.put("content", message.content().stream().map(AnthropicLlmClient::toBlock).toList());
            messages.add(m);
        }
        body.put("messages", messages);
        if (request.tools() != null && !request.tools().isEmpty()) {
            body.put("tools", request.tools().stream().map(AnthropicLlmClient::toTool).toList());
        }
        return body;
    }

    private static Map<String, Object> toTool(ToolDefinition tool) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("name", tool.name());
        t.put("description", tool.description());
        t.put("input_schema", tool.inputSchema());
        return t;
    }

    private static Map<String, Object> toBlock(ContentBlock block) {
        return switch (block) {
            case ContentBlock.Text text -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("type", "text");
                m.put("text", text.text());
                yield m;
            }
            case ContentBlock.ToolUse use -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("type", "tool_use");
                m.put("id", use.id());
                m.put("name", use.name());
                m.put("input", use.input());
                yield m;
            }
            case ContentBlock.ToolResultBlock result -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("type", "tool_result");
                m.put("tool_use_id", result.toolUseId());
                m.put("content", result.content());
                yield m;
            }
            case ContentBlock.Raw raw -> raw.value();
        };
    }

    @SuppressWarnings("unchecked")
    private static LlmResponse parse(String body) {
        Map<String, Object> root;
        try {
            root = Json.fromJson(body, Map.class);
        } catch (RuntimeException e) {
            throw new LlmClientException("LLM 응답 JSON 파싱 실패", e);
        }
        if (root == null || !(root.get("content") instanceof List<?> rawBlocks)) {
            throw new LlmClientException("LLM 응답에 content가 없습니다", -1);
        }
        List<ContentBlock> content = new ArrayList<>();
        for (Object item : rawBlocks) {
            Map<String, Object> block = (Map<String, Object>) item;
            Object type = block.get("type");
            if ("text".equals(type)) {
                content.add(new ContentBlock.Text(String.valueOf(block.getOrDefault("text", ""))));
            } else if ("tool_use".equals(type)) {
                Object input = block.get("input");
                Map<String, Object> inputMap =
                        input instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
                content.add(
                        new ContentBlock.ToolUse(
                                String.valueOf(block.get("id")),
                                String.valueOf(block.get("name")),
                                inputMap));
            } else {
                content.add(new ContentBlock.Raw(block));
            }
        }
        return new LlmResponse(
                List.copyOf(content),
                stopReason(root.get("stop_reason")),
                usage(root.get("usage")));
    }

    private static StopReason stopReason(Object value) {
        if (value == null) {
            return StopReason.OTHER;
        }
        return switch (value.toString()) {
            case "end_turn" -> StopReason.END_TURN;
            case "tool_use" -> StopReason.TOOL_USE;
            case "max_tokens" -> StopReason.MAX_TOKENS;
            default -> StopReason.OTHER;
        };
    }

    private static Usage usage(Object value) {
        if (value instanceof Map<?, ?> map) {
            return new Usage(intOf(map.get("input_tokens")), intOf(map.get("output_tokens")));
        }
        return new Usage(0, 0);
    }

    private static int intOf(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    @SuppressWarnings("unchecked")
    private static String errorMessage(HttpResponse<String> response) {
        String detail = "";
        try {
            Map<String, Object> root = Json.fromJson(response.body(), Map.class);
            if (root != null && root.get("error") instanceof Map<?, ?> error) {
                Object type = ((Map<String, Object>) error).get("type");
                Object message = ((Map<String, Object>) error).get("message");
                detail = " " + type + ": " + message;
            }
        } catch (RuntimeException ignored) {
            // 본문이 JSON이 아니면 상태 코드만 사용한다
        }
        return "LLM 호출 실패 (HTTP " + response.statusCode() + ")" + detail;
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
