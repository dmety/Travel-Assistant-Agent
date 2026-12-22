package com.travelassistant.server.service.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.travelassistant.server.infrastructure.ai.DeepSeekClient;
import com.travelassistant.server.infrastructure.ai.DeepSeekClient.ModelTurn;
import com.travelassistant.server.infrastructure.ai.DeepSeekClient.ToolCall;
import com.travelassistant.server.service.agent.AgentUnavailableException;
import com.travelassistant.server.service.intent.ConversationState;
import com.travelassistant.server.service.intent.ConversationTurn;
import com.travelassistant.server.service.place.FamousPlaces;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 对话 Agent：Java 控制规划阶段与工具边界，模型选择查询并解释结果。
 *
 * <p>但边界仍然在 Java：
 *
 * <ul>
 *   <li>工具最多调 6 次、最多 5 轮，总预算 45 秒，防止模型绕圈；
 *   <li>所有数字、地名、票价、餐馆都来自工具，模型编不出来；
 *   <li>回复会剥掉 Markdown 与网址（模型爱补一个并不存在的「官方链接」）；
 *   <li>模型不可用时 {@code reply=null}，调用方回退到既有的意图解析 + 编排链路。
 * </ul>
 */
@Service
public class ChatAgent {
    private static final Logger log = LoggerFactory.getLogger(ChatAgent.class);

    /** 模型最多来回几轮。实测正常问答 2~3 轮足够，多出来的通常是模型在重复查同一件事。 */
    private static final int MAX_STEPS = 5;

    private static final int MAX_TOOL_CALLS = 6;

    /** 带进模型的历史消息条数。每一轮历史都会在每一次模型调用里重发，所以这个数字直接 乘上调用次数：10 轮改成 6 轮，一轮对话最多少发约 3K 字符。 */
    private static final int MAX_HISTORY = 6;

    /** 行程答案要逐日转述工具结果；普通问答仍由提示词保持简短。 */
    private static final int REPLY_TOKENS = 1400;

    private static final int MAX_REPLY = 1800;
    private static final long BUDGET_MS = 45_000L;

    private final PlanningArguments planningArguments;
    private final DeepSeekClient model;
    private final ChatTools tools;
    private final DraftReplyFactory draftReplies;
    private final ObjectMapper mapper;

    public ChatAgent(DeepSeekClient model, ChatTools tools, ObjectMapper mapper) {
        this.model = model;
        this.tools = tools;
        this.mapper = mapper;
        this.planningArguments = new PlanningArguments(mapper);
        this.draftReplies = new DraftReplyFactory(mapper);
    }

    /**
     * 跑一轮对话。
     *
     * @param message 用户这句话
     * @param history 最近几轮对话（越靠后越近）
     * @param state 本轮已确认的槽位，作为「接着聊」的依据
     */
    public ChatReply chat(String message, List<ConversationTurn> history, ConversationState state) {
        return run(message, history, state, List.of(), null);
    }

    public ChatReply chat(
            String message,
            List<ConversationTurn> history,
            ConversationState state,
            List<String> images) {
        return run(message, history, state, images, null);
    }

    /** 与 {@link #chat} 使用同一工具流程，并将模型公开输出增量实时交给调用方。 */
    public ChatReply chatStream(
            String message,
            List<ConversationTurn> history,
            ConversationState state,
            Consumer<String> onDelta) {
        return run(message, history, state, List.of(), onDelta);
    }

    public ChatReply chatStream(
            String message,
            List<ConversationTurn> history,
            ConversationState state,
            List<String> images,
            Consumer<String> onDelta) {
        return run(message, history, state, images, onDelta);
    }

    private ChatReply run(
            String message,
            List<ConversationTurn> history,
            ConversationState state,
            List<String> images,
            Consumer<String> onDelta) {
        String text = message == null ? "" : message.strip();
        List<String> attachedImages = images == null ? List.of() : List.copyOf(images);
        ConversationState known = state == null ? ConversationState.empty() : state;
        // 结合历史会话更新出行条件，供后续模型调用和工具查询使用。
        // 旧会话可能存着「华山→济南」这种错城市：著名景点以权威归属为准，
        // 否则第二轮「4天3人」会照着济南/成都排一版跨省草案
        FamousPlaces.Entry activePlace = activePlace(text, history);
        known = reconcile(known, activePlace);
        if (attachedImages.isEmpty()) {
            known = TripRequirements.update(model, mapper, known, text, history);
        }
        if ("question".equals(known.planning().get("_intent"))
                && known.planning().get("_budgetSummary") instanceof String summary
                && text.matches("(?s).*(包含|够不够|够吗|预算缺口).*")
                && text.matches("(?s).*(费用|预算|高铁|住宿|元).*")) {
            if (onDelta != null) {
                onDelta.accept(summary);
            }
            return new ChatReply(summary, List.of(), List.of(), known, "agent", null);
        }
        if (Boolean.TRUE.equals(known.planning().get("_understandingError"))
                && known.planning().containsKey("_lastQuestion")) {
            return new ChatReply(
                    "这轮需求未能可靠识别，已保留之前的条件。请换一种说法补充；没有清空需求或开始新规划。",
                    List.of(),
                    List.of(),
                    known,
                    "agent",
                    null);
        }
        known = PlanningContext.migrateLegacyPhase(known, text, history);
        if (known.planning().get("_uiAction") instanceof Map<?, ?> action
                && "MAP_VIEW".equals(action.get("type"))) {
            Object day = action.get("day"), mode = action.get("mode");
            if (day instanceof Number n
                    && n.intValue() >= 0
                    && n.intValue() <= 30
                    && List.of("OVERVIEW", "WALKING", "DRIVING").contains(mode)) {
                return new ChatReply(
                        "打开所选行程地图。",
                        List.of(
                                new ChatTools.Card(
                                        "map_action",
                                        "MAP_VIEW",
                                        Map.of("day", n.intValue(), "mode", mode))),
                        List.of(),
                        known,
                        "agent",
                        null);
            }
        }
        PlanningContext context = PlanningContext.from(known);
        if (context.structured()
                && attachedImages.isEmpty()
                && (context.intent().equals("start")
                        || context.collecting()
                                && (context.intent().equals("update")
                                        || context.intent().equals("weather")
                                                && known.city() != null
                                                && known.planning()
                                                        .containsKey("weatherRequest")))) {
            return intakeReply(known, onDelta);
        }
        if (text.isEmpty() && attachedImages.isEmpty()) {
            return new ChatReply(
                    "想聊点什么？说个城市和天数，我来排行程。", List.of(), List.of(), known, "agent", null);
        }
        if (model == null || !model.configured()) {
            var local = localPreference(text, known);
            if (local != null) return local;
            return new ChatReply(
                    null,
                    List.of(),
                    List.of(),
                    known,
                    "unavailable",
                    "未配置模型密钥（DEEPSEEK_API_KEY），已回退到规则解析");
        }

        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", ChatPrompt.build(known, activePlace)));
        for (ConversationTurn turn : trim(history)) {
            messages.add(Map.of("role", turn.role(), "content", turn.text()));
        }
        messages.add(Map.of("role", "user", "content", userContent(text, attachedImages)));

        return executeAgentLoop(
                messages, known, activePlace, text, attachedImages, onDelta, context);
    }

    private ChatReply localPreference(String text, ConversationState state) {
        if (tools == null
                || !text.contains("武汉")
                || text.length() > 128
                || !text.matches(".*(推荐|哪里|适合|想去|想找).*")
                || text.matches(".*(行程|路线|天气|预订|美食|酒店|几天|几点开|门票多少钱).*")) return null;
        String q = text.replaceAll("武汉市?|推荐|哪里|适合|想去|想找|的地方", "");
        var result = tools.preferences("武汉", q, 5, text, null, null);
        if (result == null || !result.ok() && !result.summary().contains("没有可靠候选")) return null;
        return new ChatReply(
                result.summary(),
                result.card() == null ? List.of() : List.of(result.card()),
                List.of(),
                state,
                "local",
                "模型不可用，展示本地候选");
    }

    private ChatReply executeAgentLoop(
            List<Map<String, Object>> messages,
            ConversationState known,
            FamousPlaces.Entry activePlace,
            String text,
            List<String> attachedImages,
            Consumer<String> onDelta,
            PlanningContext context) {
        List<ChatTools.Card> cards = new ArrayList<>();
        List<ChatReply.ToolTrace> trace = new ArrayList<>();
        ConversationState carried = known;
        String lastContent = null;
        int calls = 0;
        boolean voted = false;
        long deadline = System.currentTimeMillis() + BUDGET_MS;

        // 在步数和时间预算内循环调用模型与工具，收集工具卡片供最终回复使用。
        for (int step = 0; step < MAX_STEPS; step++) {
            ModelTurn turn;
            StreamingReply streaming = onDelta == null ? null : new StreamingReply(onDelta);
            try {
                turn = requestTurn(messages, attachedImages, streaming);
            } catch (AgentUnavailableException e) {
                var local = localPreference(text, carried);
                if (local != null) return local;
                log.warn("对话 Agent 调用失败：{}", e.getMessage());
                return new ChatReply(null, cards, trace, carried, "unavailable", e.getMessage());
            } catch (RuntimeException e) {
                var local = localPreference(text, carried);
                if (local != null) return local;
                log.warn("对话 Agent 调用异常：{}", e.getMessage());
                return new ChatReply(null, cards, trace, carried, "unavailable", "模型调用异常");
            }
            if (turn.content() != null && !turn.content().isBlank()) {
                lastContent = turn.content();
            }
            if (!turn.wantsTools()) {
                ChatReply completed = reply(lastContent, cards, trace, carried, null);
                if (onDelta != null && completed.reply() != null) {
                    streaming.finish(completed.reply());
                }
                return completed;
            }
            announceTools(onDelta, turn, streaming);
            messages.add(assistantMessage(turn));

            for (ToolCall call : turn.toolCalls()) {
                if (skipTool(messages, calls, voted, call)) {
                    continue;
                }
                calls++;
                String args = reconcileArgs(call.arguments(), activePlace);
                if ("draft_itinerary".equals(call.name()) && context.intent().equals("question")) {
                    messages.add(
                            Map.of(
                                    "role",
                                    "tool",
                                    "tool_call_id",
                                    call.id(),
                                    "content",
                                    "用户本轮只提问，不生成新方案。请直接回答修改方法或问题，不能宣称已修改。"));
                    continue;
                }
                if ("draft_itinerary".equals(call.name())) {
                    args = planningArguments.inheritPlanning(args, carried);
                }
                if ("draft_itinerary".equals(call.name())) {
                    ChatReply pending =
                            checkDraftRequirements(
                                    context, carried, text, args, cards, trace, onDelta);
                    if (pending != null) {
                        return pending;
                    }
                }
                ChatTools.Outcome outcome = callTool(text, onDelta, cards, carried, call, args);
                if ("vote_plan".equals(call.name())) {
                    voted = true;
                }
                String toolSummary = recordToolResult(messages, cards, trace, call, outcome);
                if ("recommend_attractions_by_preference".equals(call.name()) && !outcome.ok()) {
                    if (onDelta != null) onDelta.accept(toolSummary);
                    return new ChatReply(toolSummary, List.of(), trace, carried, "local", null);
                }
                if ("draft_itinerary".equals(call.name()) && !outcome.ok()) {
                    return draftReplies.failure(toolSummary, carried, cards, trace, onDelta);
                }
                carried = planningArguments.track(carried, call.name(), args);
                if ("draft_itinerary".equals(call.name()) && outcome.ok()) {
                    return draftReplies.generated(outcome, known, carried, cards, trace, onDelta);
                }
            }
            if (System.currentTimeMillis() > deadline) {
                messages.add(Map.of("role", "user", "content", "时间到了，请直接用已经查到的信息回答，不要再调用工具。"));
                break;
            }
        }

        // 轮数或时间用尽时直接返回已流式输出的规划文本和已查结果，不再追加一次模型收尾调用。
        return reply(lastContent, cards, trace, carried, "这次查得比较久，先给你已经查到的结果。");
    }

    private ModelTurn requestTurn(
            List<Map<String, Object>> messages,
            List<String> attachedImages,
            StreamingReply streaming) {
        // 在上游模型仍在生成词元时，转发清理后的稳定前缀。
        if (streaming == null) {
            return attachedImages.isEmpty()
                    ? model.chat(messages, ChatTools.SPECS, REPLY_TOKENS)
                    : model.chat(messages, ChatTools.SPECS, REPLY_TOKENS, model.visionModel());
        } else {
            return attachedImages.isEmpty()
                    ? model.chatStream(messages, ChatTools.SPECS, REPLY_TOKENS, streaming::append)
                    : model.chatStream(
                            messages,
                            ChatTools.SPECS,
                            REPLY_TOKENS,
                            model.visionModel(),
                            streaming::append);
        }
    }

    private ChatReply checkDraftRequirements(
            PlanningContext context,
            ConversationState carried,
            String text,
            String args,
            List<ChatTools.Card> cards,
            List<ChatReply.ToolTrace> trace,
            Consumer<String> onDelta) {
        if (context.collecting() && !context.confirmed()) {
            String pending =
                    context.structured()
                            ? TripRequirements.summary(carried)
                            : "【规划条件待确认】请确认条件后再生成攻略。";
            if (onDelta != null) {
                onDelta.accept(pending);
            }
            return new ChatReply(pending, cards, trace, carried, "agent", null);
        }
        if (context.collecting()
                && !PlanningContext.explicitQuickDraft(text)
                && !context.intent().equals("preview")
                && !hasDepartureDate(args)) {
            String missing =
                    "【规划条件待确认】出发日期尚未确定，暂不能生成可执行的逐日攻略。"
                            + "按天气选日的条件还未完成，目的地预报和满足条件的日期仍需核验；"
                            + "预报不足时只能保留为待定。确定日期后再规划；如只想预览，可回复‘先出初稿’。";
            if (onDelta != null) {
                onDelta.accept(missing);
            }
            return new ChatReply(missing, cards, trace, carried, "agent", null);
        }
        if (context.collecting()
                && !PlanningContext.explicitQuickDraft(text)
                && !TripRequirements.budgetScopeConfirmed(carried)) {
            String pending = TripRequirements.summary(carried);
            if (onDelta != null) {
                onDelta.accept(pending);
            }
            return new ChatReply(pending, cards, trace, carried, "agent", null);
        }
        return null;
    }

    private static Object userContent(String text, List<String> images) {
        if (images == null || images.isEmpty()) {
            return text;
        }
        List<Map<String, Object>> parts = new ArrayList<>();
        parts.add(Map.of("type", "text", "text", text));
        for (String image : images) {
            parts.add(Map.of("type", "image_url", "image_url", Map.of("url", image)));
        }
        return parts;
    }

    private boolean hasDepartureDate(String args) {
        try {
            String date = mapper.readTree(args).path("departDate").asText("");
            java.time.LocalDate.parse(date);
            return true;
        } catch (Exception invalid) {
            return false;
        }
    }

    private ChatReply intakeReply(ConversationState state, Consumer<String> delta) {
        String summary = TripRequirements.summary(state);
        Map<String, Object> planning = new LinkedHashMap<>(state.planning());
        planning.put("_lastQuestion", summary);
        if (delta != null) {
            delta.accept(summary);
        }
        List<ChatTools.Card> cards = new ArrayList<>();
        List<ChatReply.ToolTrace> traces = new ArrayList<>();
        String weather = String.valueOf(planning.getOrDefault("weatherRequest", ""));
        String weatherKey =
                state.city() + ":" + planning.getOrDefault("departDate", "") + ":" + state.days();
        if (!weather.isBlank()
                && state.city() != null
                && !weatherKey.equals(planning.get("_weatherQueriedKey"))) {
            try {
                if (delta != null) {
                    delta.accept("\n\n正在查询旅行日期的天气预报…\n");
                }
                var result =
                        tools.execute(
                                "get_weather",
                                mapper.writeValueAsString(Map.of("city", state.city())));
                if (result != null) {
                    if (result.card() != null) {
                        cards.add(result.card());
                    }
                    summary += "\n\n天气查询：" + result.summary();
                    if (result.card() != null
                            && planning.containsKey("departDate")
                            && state.days() != null) {
                        JsonNode forecast = mapper.valueToTree(result.card().data());
                        java.util.Set<String> dates = new java.util.HashSet<>();
                        for (JsonNode day : forecast.path("days")) {
                            dates.add(day.path("date").asText());
                        }
                        var start =
                                java.time.LocalDate.parse(planning.get("departDate").toString());
                        List<String> missing = new ArrayList<>();
                        for (int i = 0; i < Math.min(30, state.days()); i++) {
                            if (!dates.contains(start.plusDays(i).toString())) {
                                missing.add(start.plusDays(i).toString());
                            }
                        }
                        if (!missing.isEmpty()) {
                            summary +=
                                    "\n本次预报未覆盖的旅行日期："
                                            + String.join("、", missing)
                                            + "；未查询到，不代表晴天或适合出行。";
                        }
                    }
                    if (result.ok()) {
                        planning.put("_weatherQueriedKey", weatherKey);
                    }
                }
            } catch (Exception unavailable) {
                summary += "\n天气暂未查询成功；此请求仍保留，不能判断旅行日期晴雨。";
            }
        }
        var updated =
                new ConversationState(
                        state.city(),
                        state.days(),
                        state.travelers(),
                        state.budget(),
                        state.preferences(),
                        planning);
        if (delta != null
                && summary.length() > String.valueOf(planning.get("_lastQuestion")).length()) {
            delta.accept(summary.substring(String.valueOf(planning.get("_lastQuestion")).length()));
        }
        return new ChatReply(summary, cards, traces, updated, "agent", null);
    }

    private ChatReply reply(
            String content,
            List<ChatTools.Card> cards,
            List<ChatReply.ToolTrace> trace,
            ConversationState state,
            String note) {
        String cleaned = clean(content);
        if (cleaned == null) {
            cleaned = cards.isEmpty() ? "这个我没查到，可以换个地名再问。" : "查到的东西都在下面了，没能组织成一句话。";
        }
        return new ChatReply(cleaned, cards, trace, state, "agent", note);
    }

    /** 这句话里的著名景点优先；没写地名时才从最近的用户轮次里找（只看用户说的话）。 */
    private static FamousPlaces.Entry activePlace(String message, List<ConversationTurn> history) {
        Optional<FamousPlaces.Entry> inMessage = FamousPlaces.find(message);
        if (inMessage.isPresent()) {
            return inMessage.get();
        }
        if (FamousPlaces.mentionsOtherPlace(message)) {
            return null;
        }
        return FamousPlaces.findInRecentUserTurns(history).orElse(null);
    }

    /** 旧 state 里的错城市不再跨轮沿用，换成景点的检索名。 */
    private ConversationState reconcile(ConversationState state, FamousPlaces.Entry place) {
        if (place == null || !FamousPlaces.conflicts(state.city(), place)) {
            return state;
        }
        log.info("会话城市「{}」与景点「{}」冲突，按「{}」检索", state.city(), place.name(), place.destination());
        return new ConversationState(
                place.destination(),
                state.days(),
                state.travelers(),
                state.budget(),
                state.preferences(),
                state.planning());
    }

    /** 模型偶尔仍会拿旧城市当 city 参数：在这种冲突下改回景点检索名。 */
    private String reconcileArgs(String rawArgs, FamousPlaces.Entry place) {
        if (place == null || rawArgs == null || rawArgs.isBlank()) {
            return rawArgs;
        }
        try {
            JsonNode node = mapper.readTree(rawArgs);
            if (!node.isObject() || !node.path("city").isTextual()) {
                return rawArgs;
            }
            if (!FamousPlaces.conflicts(node.path("city").asText("").strip(), place)) {
                return rawArgs;
            }
            ((ObjectNode) node).put("city", place.destination());
            return mapper.writeValueAsString(node);
        } catch (Exception e) {
            return rawArgs;
        }
    }

    private Map<String, Object> assistantMessage(ModelTurn turn) {
        List<Map<String, Object>> calls = new ArrayList<>();
        for (ToolCall call : turn.toolCalls()) {
            Map<String, Object> function = new LinkedHashMap<>();
            function.put("name", call.name());
            function.put("arguments", call.arguments());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", call.id());
            item.put("type", "function");
            item.put("function", function);
            calls.add(item);
        }
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", turn.content() == null ? "" : turn.content());
        message.put("tool_calls", calls);
        return message;
    }

    private List<ConversationTurn> trim(List<ConversationTurn> history) {
        if (history == null || history.isEmpty()) {
            return List.of();
        }
        List<ConversationTurn> usable = new ArrayList<>();
        for (ConversationTurn turn : history) {
            if (turn != null && turn.usable()) {
                usable.add(turn);
            }
        }
        return usable.size() <= MAX_HISTORY
                ? usable
                : usable.subList(usable.size() - MAX_HISTORY, usable.size());
    }

    /**
     * 清理模型回答：去掉 Markdown 记号与网址，压成一段话。
     *
     * <p>网址一律剥掉——被问「官方链接」时模型最容易编一个看起来很像的 URL， 而这个项目根本没有那种页面，放出去就是把幻觉当事实。
     */
    static String correctWeekdays(String text) {
        var pattern =
                java.util.regex.Pattern.compile(
                        "(\\d{4})[年-](\\d{1,2})[月-](\\d{1,2})日?([（(，,、是为\\s]*)(?:星期|周)([一二三四五六日天])");
        var matcher = pattern.matcher(text);
        StringBuffer out = new StringBuffer();
        while (matcher.find()) {
            String replacement = matcher.group();
            try {
                var date =
                        java.time.LocalDate.of(
                                Integer.parseInt(matcher.group(1)),
                                Integer.parseInt(matcher.group(2)),
                                Integer.parseInt(matcher.group(3)));
                replacement =
                        replacement.substring(0, replacement.length() - 1)
                                + "一二三四五六日".charAt(date.getDayOfWeek().getValue() - 1);
            } catch (java.time.DateTimeException ignored) {
            }
            matcher.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * A short look-behind protects split URLs, formatting markers and date/weekday pairs. No
     * whole-turn buffering: every stable prefix is published inside the model callback.
     */
    private final class StreamingReply {
        private static final int TAIL = 24;
        private final StringBuilder raw = new StringBuilder();
        private final Consumer<String> output;
        private int emitted;

        StreamingReply(Consumer<String> output) {
            this.output = output;
        }

        void append(String token) {
            if (token == null || token.isEmpty()) {
                return;
            }
            raw.append(token);
            String value = clean(raw.toString());
            if (value != null) {
                publish(value, Math.max(0, value.length() - TAIL));
            }
        }

        void finish(String value) {
            if (value != null) {
                publish(value, value.length());
            }
        }

        private void publish(String value, int end) {
            // 流式输出时保留完整的 UTF-16 代理对，避免截断字符。
            if (end > 0
                    && end < value.length()
                    && Character.isHighSurrogate(value.charAt(end - 1))) {
                end--;
            }
            if (end > emitted) {
                output.accept(value.substring(emitted, end));
                emitted = end;
            }
        }
    }

    private String clean(String content) {
        if (content == null || content.isBlank()) {
            return null;
        }
        String s =
                correctWeekdays(content)
                        .replace("**", "")
                        .replace("`", "")
                        .replaceAll("(?m)^\\s*#{1,6}\\s*", "")
                        .replaceAll("(?m)^\\s*[-*]\\s+", "· ")
                        .replaceAll("https?://\\S+", "")
                        .replaceAll("www\\.\\S+", "")
                        .replaceAll("[ \\t]+", " ")
                        .strip();
        if (s.length() < 2) {
            return null;
        }
        return s.length() > MAX_REPLY ? s.substring(0, MAX_REPLY) + "…" : s;
    }

    private ChatTools.Outcome callTool(
            String text,
            Consumer<String> onDelta,
            List<ChatTools.Card> cards,
            ConversationState carried,
            ToolCall call,
            String args) {
        // 所有子 Agent 收集到的信息全量交给主 Agent 整理草案，再由评委投票。
        // vote_plan 因此会收到此前工具产生的全部卡片；其他工具不感知这个内部字段。
        if (onDelta != null && "draft_itinerary".equals(call.name())) {
            onDelta.accept("正在生成逐日安排并检查交通、费用与已确认条件…\n");
        }
        return switch (ChatTools.contextFor(call.name())) {
            case CARDS -> tools.execute(call.name(), args, new ArrayList<>(cards));
            case REQUEST ->
                    tools.execute(
                            call.name(),
                            args,
                            List.of(),
                            text + "\n" + carried.planning().getOrDefault("weatherRequest", ""));
            case NONE -> tools.execute(call.name(), args);
        };
    }

    private String recordToolResult(
            List<Map<String, Object>> messages,
            List<ChatTools.Card> cards,
            List<ChatReply.ToolTrace> trace,
            ToolCall call,
            ChatTools.Outcome outcome) {
        messages.add(
                Map.of("role", "tool", "tool_call_id", call.id(), "content", outcome.summary()));
        String toolSummary = outcome.summary() == null ? "" : outcome.summary();
        if (toolSummary.length() > 4000) {
            toolSummary = toolSummary.substring(0, 4000) + "…（输出已截断）";
        }
        trace.add(
                new ChatReply.ToolTrace(
                        call.name(),
                        ChatTools.label(call.name()),
                        outcome.ok(),
                        toolSummary,
                        outcome.disclaimers()));
        if (outcome.card() != null) {
            cards.add(outcome.card());
        }

        return toolSummary;
    }

    private void announceTools(Consumer<String> onDelta, ModelTurn turn, StreamingReply streaming) {
        if (onDelta != null) {
            streaming.finish(clean(turn.content()));
            if (turn.content().isBlank()) {
                String planned =
                        turn.toolCalls().stream()
                                .map(call -> ChatTools.label(call.name()))
                                .distinct()
                                .limit(4)
                                .reduce((left, right) -> left + "、" + right)
                                .orElse("资料");
                onDelta.accept("我先查询：" + planned + "。\n\n");
            } else {
                onDelta.accept("\n\n");
            }
        }
    }

    private boolean skipTool(
            List<Map<String, Object>> messages, int calls, boolean voted, ToolCall call) {
        if (calls >= MAX_TOOL_CALLS) {
            messages.add(
                    Map.of(
                            "role",
                            "tool",
                            "tool_call_id",
                            call.id(),
                            "content",
                            "工具调用次数已达上限，请直接用已有信息回答。"));
            return true;
        }
        // 一轮只投一次票。模型偶尔会在同一轮里反复触发 vote_plan（换城市名、补参数），
        // 每多一次就是一次额外模型调用加六个评委 invoke，是这条链路上最贵的重复开销。
        if ("vote_plan".equals(call.name()) && voted) {
            messages.add(
                    Map.of(
                            "role",
                            "tool",
                            "tool_call_id",
                            call.id(),
                            "content",
                            "本轮已经投过一次票，直接引用上面的投票结果回答，不要再投。"));
            return true;
        }
        return false;
    }
}
