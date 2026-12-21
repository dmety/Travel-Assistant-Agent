package com.travelassistant.server.infrastructure.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.service.agent.AgentUnavailableException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/**
 * 模型客户端成功路径与失败路径。
 *
 * <p>此前规划接口的测试全部在无密钥状态下跑降级分支，{@code DeepSeekClient.complete()} 的成功分支覆盖率为 0。这里用
 * MockRestServiceServer 拦截，不发真实请求， 保证「模型返回正常文本时确实能解析」这条路径有自动化回归。
 */
@DisplayName("模型客户端成功与失败路径")
class DeepSeekClientTest {

    private final RestTemplate restTemplate = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();

    private DeepSeekClient client(String key) {
        return new DeepSeekClient(restTemplate, key, "http://mock.local", "deepseek-chat");
    }

    @Test
    @DisplayName("成功路径：解析 choices[0].message.content 并去除首尾空白")
    void parsesSuccessfulCompletion() {
        server.expect(requestTo("http://mock.local/chat/completions"))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andRespond(
                        withSuccess(
                                """
            {"choices":[{"message":{"role":"assistant","content":"  已核验的建议文本  "}}]}
            """,
                                MediaType.APPLICATION_JSON));

        assertThat(client("test-key").complete("system", "user")).isEqualTo("已核验的建议文本");
        server.verify();
    }

    @Test
    @DisplayName("成功路径：把响应里的 usage 累加进用量快照，含缓存命中数")
    void recordsUsageCounters() {
        server.expect(requestTo("http://mock.local/chat/completions"))
                .andRespond(
                        withSuccess(
                                """
            {"choices":[{"message":{"role":"assistant","content":"ok"}}],
             "usage":{"prompt_tokens":1200,"completion_tokens":80,
                      "prompt_cache_hit_tokens":960}}
            """,
                                MediaType.APPLICATION_JSON));

        DeepSeekClient client = client("test-key");
        assertThat(client.usageSnapshot()).containsEntry("calls", 0L);
        client.complete("system", "user");
        // 只看 prompt_tokens 会高估成本，缓存命中部分单价约为五十分之一，必须单独记
        assertThat(client.usageSnapshot())
                .containsEntry("calls", 1L)
                .containsEntry("promptTokens", 1200L)
                .containsEntry("completionTokens", 80L)
                .containsEntry("cachedPromptTokens", 960L);
        server.verify();
    }

    @Test
    @DisplayName("响应没有 usage 字段：照常返回文本，记录调用并保持用量为零")
    void missingUsageIsTolerated() {
        server.expect(requestTo("http://mock.local/chat/completions"))
                .andRespond(
                        withSuccess(
                                """
            {"choices":[{"message":{"role":"assistant","content":"ok"}}]}
            """,
                                MediaType.APPLICATION_JSON));

        DeepSeekClient client = client("test-key");
        assertThat(client.complete("system", "user")).isEqualTo("ok");
        assertThat(client.usageSnapshot())
                .containsEntry("calls", 1L)
                .containsEntry("promptTokens", 0L);
        server.verify();
    }

    @Test
    @DisplayName("未配置密钥：不发出请求并说明原因")
    void unconfiguredDoesNotCallOut() {
        assertThat(client("").configured()).isFalse();
        assertThatThrownBy(() -> client("").complete("s", "u"))
                .isInstanceOf(AgentUnavailableException.class)
                .hasMessageContaining("DEEPSEEK_API_KEY");
        server.verify();
    }

    @Test
    @DisplayName("401：翻成可操作提示，密钥原文不进异常")
    void authFailureIsExplainedWithoutLeakingKey() {
        server.expect(requestTo(containsString("/chat/completions")))
                .andRespond(
                        withStatus(HttpStatus.UNAUTHORIZED)
                                .contentType(MediaType.APPLICATION_JSON)
                                .body("{\"error\":\"invalid\"}"));

        assertThatThrownBy(() -> client("super-secret-key").complete("s", "u"))
                .isInstanceOf(AgentUnavailableException.class)
                .hasMessageContaining("密钥无效")
                .hasMessageNotContaining("super-secret-key");
        server.verify();
    }

    @Test
    @DisplayName("响应缺少 content：明确拒绝而不是返回空串")
    void emptyContentIsRejected() {
        server.expect(requestTo(containsString("/chat/completions")))
                .andRespond(
                        withSuccess(
                                "{\"choices\":[{\"message\":{}}]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client("test-key").complete("s", "u"))
                .isInstanceOf(AgentUnavailableException.class)
                .hasMessageContaining("内容为空");
        server.verify();
    }

    @Test
    @DisplayName("附图对话选择视觉模型并按 Chat Completions 多模态格式发送")
    void sendsImageWithVisionModel() {
        String dataUrl = "data:image/png;base64,AA==";
        server.expect(requestTo("http://mock.local/chat/completions"))
                .andExpect(
                        org.springframework.test.web.client.match.MockRestRequestMatchers.content()
                                .string(containsString("\"model\":\"deepseek-flash\"")))
                .andExpect(
                        org.springframework.test.web.client.match.MockRestRequestMatchers.content()
                                .string(containsString(dataUrl)))
                .andRespond(
                        withSuccess(
                                "{\"choices\":[{\"message\":{\"content\":\"看到了图片\"}}]}",
                                MediaType.APPLICATION_JSON));

        var imagePart =
                java.util.Map.of(
                        "type", "image_url", "image_url", java.util.Map.of("url", dataUrl));
        var textPart = java.util.Map.of("type", "text", "text", "请看这张图");
        var userMessage =
                java.util.Map.<String, Object>of(
                        "role", "user", "content", List.of(textPart, imagePart));
        assertThat(
                        client("test-key")
                                .chat(List.of(userMessage), List.of(), 400, "deepseek-flash")
                                .content())
                .isEqualTo("看到了图片");
        server.verify();
    }

    @Test
    @DisplayName("用量快照含失败数 / 失败率 / 平均时延 / 最近失败原因")
    void tracksErrorsAndLatencyInSnapshot() {
        DeepSeekClient client = client("test-key");
        // 一次成功 + 一次 401 失败：totalRequests=2、errors=1、failureRate=0.5
        server.expect(requestTo(containsString("/chat/completions")))
                .andRespond(
                        withSuccess(
                                """
            {"choices":[{"message":{"role":"assistant","content":"ok"}}],
             "usage":{"prompt_tokens":100,"completion_tokens":20}}
            """,
                                MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/chat/completions")))
                .andRespond(
                        withStatus(HttpStatus.UNAUTHORIZED)
                                .contentType(MediaType.APPLICATION_JSON)
                                .body("{\"error\":\"invalid\"}"));

        assertThat(client.complete("s", "u")).isEqualTo("ok");
        assertThatThrownBy(() -> client.complete("s", "u"))
                .isInstanceOf(AgentUnavailableException.class);

        var snapshot = client.usageSnapshot();
        assertThat(snapshot)
                .containsEntry("calls", 1L)
                .containsEntry("errors", 1L)
                .containsEntry("totalRequests", 2L)
                .containsEntry("failureRate", 0.5d)
                .containsEntry("totalTokens", 120L);
        assertThat(((Number) snapshot.get("avgLatencyMs")).doubleValue())
                .isGreaterThanOrEqualTo(0d);
        assertThat(((Number) snapshot.get("lastLatencyMs")).longValue()).isGreaterThanOrEqualTo(0L);
        assertThat((String) snapshot.get("lastError")).contains("密钥无效");
        assertThat((String) snapshot.get("lastError")).doesNotContain("test-key");
        server.verify();
    }

    @Test
    @DisplayName("无失败时 failureRate 为 0，避免除以零")
    void noCallsMeansZeroFailureRate() {
        var snapshot = client("test-key").usageSnapshot();
        assertThat(snapshot)
                .containsEntry("calls", 0L)
                .containsEntry("errors", 0L)
                .containsEntry("failureRate", 0d)
                .containsEntry("avgLatencyMs", 0d);
        assertThat(snapshot.get("lastError")).isNull();
    }

    @Test
    @DisplayName("流式响应：逐段回传正文、拼接工具调用并记录 usage 时延")
    void streamsContentToolCallsAndUsage() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String first =
                mapper.writeValueAsString(
                        Map.of(
                                "choices",
                                List.of(
                                        Map.of(
                                                "index",
                                                0,
                                                "delta",
                                                Map.of(
                                                        "content",
                                                        "你",
                                                        "tool_calls",
                                                        List.of(
                                                                Map.of(
                                                                        "index",
                                                                        0,
                                                                        "id",
                                                                        "call_1",
                                                                        "function",
                                                                        Map.of(
                                                                                "name",
                                                                                "search_",
                                                                                "arguments",
                                                                                "{\"city\":")),
                                                                Map.of(
                                                                        "index",
                                                                        1,
                                                                        "function",
                                                                        Map.of(
                                                                                "name",
                                                                                "weather"))))))));
        String second =
                mapper.writeValueAsString(
                        Map.of(
                                "choices",
                                List.of(
                                        Map.of(
                                                "index",
                                                0,
                                                "delta",
                                                Map.of(
                                                        "content",
                                                        "好",
                                                        "tool_calls",
                                                        List.of(
                                                                Map.of(
                                                                        "index",
                                                                        0,
                                                                        "function",
                                                                        Map.of(
                                                                                "name",
                                                                                "attractions",
                                                                                "arguments",
                                                                                "\"杭州\"}"))))))));
        String usage =
                mapper.writeValueAsString(
                        Map.of(
                                "choices",
                                List.of(),
                                "usage",
                                Map.of(
                                        "prompt_tokens",
                                        12,
                                        "completion_tokens",
                                        3,
                                        "prompt_cache_hit_tokens",
                                        5)));
        String stream =
                "data: "
                        + first
                        + "\n\n"
                        + "data: "
                        + second
                        + "\n\n"
                        + "data: "
                        + usage
                        + "\n\n"
                        + "data: [DONE]\n\n";
        server.expect(requestTo("http://mock.local/chat/completions"))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(content().string(containsString("\"stream\":true")))
                .andExpect(content().string(containsString("\"include_usage\":true")))
                .andExpect(content().string(containsString("\"model\":\"deepseek-flash\"")))
                .andRespond(withSuccess(stream, MediaType.TEXT_EVENT_STREAM));

        DeepSeekClient client = client("test-key");
        List<String> deltas = new ArrayList<>();
        var turn =
                client.chatStream(
                        List.of(Map.of("role", "user", "content", "杭州")),
                        List.of(Map.of("type", "function", "function", Map.of("name", "search"))),
                        120,
                        "deepseek-flash",
                        deltas::add);

        assertThat(turn.content()).isEqualTo("你好");
        assertThat(deltas).containsExactly("你", "好");
        assertThat(turn.toolCalls()).hasSize(2);
        assertThat(turn.toolCalls().get(0).id()).isEqualTo("call_1");
        assertThat(turn.toolCalls().get(0).name()).isEqualTo("search_attractions");
        assertThat(turn.toolCalls().get(0).arguments()).isEqualTo("{\"city\":\"杭州\"}");
        assertThat(turn.toolCalls().get(1).id()).isEqualTo("call-1");
        assertThat(turn.toolCalls().get(1).arguments()).isEqualTo("{}");
        assertThat(client.usageSnapshot())
                .containsEntry("calls", 1L)
                .containsEntry("promptTokens", 12L)
                .containsEntry("completionTokens", 3L)
                .containsEntry("cachedPromptTokens", 5L);
        assertThat(((Number) client.usageSnapshot().get("lastLatencyMs")).longValue())
                .isGreaterThanOrEqualTo(0L);
        server.verify();
    }

    @Test
    @DisplayName("流式响应未发送 DONE：拒绝不完整结果")
    void rejectsPrematureStreamEnd() {
        server.expect(requestTo("http://mock.local/chat/completions"))
                .andRespond(
                        withSuccess(
                                "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\n",
                                MediaType.TEXT_EVENT_STREAM));

        assertThatThrownBy(
                        () ->
                                client("test-key")
                                        .chatStream(List.of(), List.of(), 300, ignored -> {}))
                .isInstanceOf(AgentUnavailableException.class)
                .hasMessageContaining("提前结束");
        server.verify();
    }

    @Test
    @DisplayName("流式服务端错误：返回受控错误信息")
    void reportsStreamErrorEvent() {
        server.expect(requestTo("http://mock.local/chat/completions"))
                .andRespond(
                        withSuccess(
                                "data: {\"error\":{\"message\":\"模型流式生成失败\"}}\n\n",
                                MediaType.TEXT_EVENT_STREAM));

        assertThatThrownBy(
                        () ->
                                client("test-key")
                                        .chatStream(List.of(), List.of(), 300, ignored -> {}))
                .isInstanceOf(AgentUnavailableException.class)
                .hasMessage("模型流式生成失败");
        server.verify();
    }

    @Test
    @DisplayName("流式调用未配置密钥：不发出网络请求")
    void unconfiguredStreamDoesNotCallOut() {
        assertThatThrownBy(() -> client("").chatStream(List.of(), List.of(), 300, ignored -> {}))
                .isInstanceOf(AgentUnavailableException.class)
                .hasMessageContaining("DEEPSEEK_API_KEY");
        server.verify();
    }
}
