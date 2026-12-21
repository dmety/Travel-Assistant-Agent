package com.travelassistant.server.service.chat.tools;

import static com.travelassistant.server.service.chat.ChatTools.Arguments.decimal;
import static com.travelassistant.server.service.chat.ChatTools.Arguments.number;
import static com.travelassistant.server.service.chat.ChatTools.Arguments.strings;
import static com.travelassistant.server.service.chat.ChatTools.Arguments.text;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.envelopeOutcome;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.planHighlight;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.service.agent.orchestration.AgentOrchestrator;
import com.travelassistant.server.service.agent.orchestration.DispatchOutcome;
import com.travelassistant.server.service.agent.orchestration.DispatchRequest;
import com.travelassistant.server.service.chat.ChatTools.Outcome;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PlanningTool {
    private final AgentOrchestrator orchestrator;
    private final ObjectMapper mapper;

    public PlanningTool(AgentOrchestrator orchestrator, ObjectMapper mapper) {
        this.orchestrator = orchestrator;
        this.mapper = mapper;
    }

    /** 天数与人数上限，口径与 {@code IntentParser} 的 1~30 保持一致：两条链路的边界不能不一样。 */
    private static final int MAX_DAYS = 30;

    private static final int MAX_TRAVELERS = 30;

    /** 用户只说地名没给天数时的自动上限；DraftAssembler 会按真实候选数收敛，不排空天。 */
    private static final int AUTO_DAYS = 5;

    public Outcome plan(JsonNode args, String userRawRequest) {
        String city = text(args, "city");
        Integer days = number(args, "days", 0) > 0 ? number(args, "days", 0) : null;
        if (city == null) {
            return new Outcome(false, "缺少 city 参数。", null);
        }
        // 用户只说地名没给天数时不再卡住追问：给一个确定性上限，DraftAssembler 按真实
        // 候选景点数收敛，不会为了凑天数排空天；天数未在卡片中作为「已确认」事实呈现。
        boolean autoDays = days == null;
        if (autoDays) {
            days = AUTO_DAYS;
        }
        // 模型给的数字不可信：与意图解析链路同一条边界，超出 1~30 就夹住并说明，
        // 不能让「999 天」一路排到 Provider 里去生成 999 个逐日条目。
        int cappedDays = Math.min(Math.max(days, 1), MAX_DAYS);
        boolean capped = !autoDays && cappedDays != days;
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("destination", city);
        context.put("days", cappedDays);
        Integer travelers = number(args, "travelers", 0) > 0 ? number(args, "travelers", 0) : null;
        if (travelers != null) {
            int cappedTravelers = Math.min(Math.max(travelers, 1), MAX_TRAVELERS);
            capped = capped || cappedTravelers != travelers;
            context.put("travelers", cappedTravelers);
            travelers = cappedTravelers;
        }
        Map<String, Object> details =
                args.path("details").isObject()
                        ? new com.fasterxml.jackson.databind.ObjectMapper()
                                .convertValue(
                                        args.get("details"),
                                        new com.fasterxml.jackson.core.type.TypeReference<
                                                Map<String, Object>>() {})
                        : new LinkedHashMap<>();
        double budget = decimal(args, "budget", 0);
        String budgetScope =
                String.valueOf(details.getOrDefault("budgetScope", ""))
                        .toLowerCase(java.util.Locale.ROOT);
        boolean perPersonBudget =
                budgetScope.contains("per_person")
                        || budgetScope.contains("人均")
                        || budgetScope.contains("每人");
        String budgetConversionNote = "";
        if (budget > 0) {
            if (perPersonBudget) {
                if (travelers == null) {
                    return new Outcome(false, "人均预算需要先确认同行人数，暂不能折算全团预算。", null);
                }
                java.math.BigDecimal perPerson = args.path("budget").decimalValue();
                java.math.BigDecimal groupTotal =
                        perPerson.multiply(java.math.BigDecimal.valueOf(travelers));
                context.put("budget", groupTotal);
                budgetConversionNote =
                        "预算折算：人均"
                                + perPerson.stripTrailingZeros().toPlainString()
                                + "元 × "
                                + travelers
                                + "人 = 全团"
                                + groupTotal.stripTrailingZeros().toPlainString()
                                + "元。";
            } else {
                context.put("budget", budget);
            }
        }
        String depart = text(args, "departDate");
        if (depart != null) {
            context.put("departDate", depart);
        }
        if (text(args, "returnDate") != null) {
            context.put("returnDate", text(args, "returnDate"));
        }
        details.put(
                "includeWeather",
                Boolean.TRUE.equals(details.get("includeWeather"))
                        || asksForWeather(userRawRequest));
        context.put("details", details);
        List<String> prefs = strings(args, "preferences");
        if (!prefs.isEmpty()) {
            context.put("preferences", prefs);
        }
        DispatchOutcome outcome =
                orchestrator.dispatch(new DispatchRequest("PLAN_DRAFT", context, Map.of()));
        boolean weatherRequested = Boolean.TRUE.equals(details.get("includeWeather"));
        Outcome result =
                envelopeOutcome(
                        orchestrator,
                        outcome,
                        "PLAN_DRAFT",
                        planHighlight(
                                outcome, weatherRequested, requestedDryWindowDays(userRawRequest)),
                        !weatherRequested);
        // 只在草案真的出现「票价未知 / 购票渠道」字段时上报对应 code，不按工具名固定挂一串免责。
        return annotatePlan(autoDays, capped, budgetConversionNote, result);
    }

    public static int requestedDryWindowDays(String request) {
        if (request == null) {
            return 0;
        }
        var matcher =
                java.util.regex.Pattern.compile(
                                "(?:连续|连着|连续\s*)?\\s*(\\d{1,2}|[一二两三四五六七八九十])\\s*天.{0,18}(?:不下雨|无雨|不下雪|无降水|晴天)")
                        .matcher(request);
        if (!matcher.find()) {
            return 0;
        }
        String raw = matcher.group(1);
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException ignored) {
            value =
                    switch (raw) {
                        case "一" -> 1;
                        case "二", "两" -> 2;
                        case "三" -> 3;
                        case "四" -> 4;
                        case "五" -> 5;
                        case "六" -> 6;
                        case "七" -> 7;
                        case "八" -> 8;
                        case "九" -> 9;
                        case "十" -> 10;
                        default -> 0;
                    };
        }
        return value >= 2 && value <= 10 ? value : 0;
    }

    private static boolean asksForWeather(String request) {
        if (request == null || request.isBlank()) {
            return false;
        }
        return List.of("天气", "下雨", "降雨", "无雨", "无降水", "晴天", "雨天", "温度", "气温", "穿什么", "带伞").stream()
                .anyMatch(request::contains);
    }

    private Outcome annotatePlan(
            boolean autoDays, boolean capped, String budgetConversionNote, Outcome result) {
        List<String> codes = new ArrayList<>(List.of("ROUTE_ESTIMATE"));
        JsonNode draftNode = mapper.valueToTree(result.card().data());
        JsonNode unknown = draftNode.findValue("unknownCostCount");
        if (unknown != null && unknown.asInt() > 0) {
            codes.add("UNVERIFIED_TICKET");
        }
        if (draftNode.findValue("channels") != null) {
            codes.add("NO_REALTIME_STOCK");
        }
        Outcome tagged = result.plusDisclaimers(codes);
        if (!budgetConversionNote.isEmpty()) {
            tagged =
                    new Outcome(
                            tagged.ok(),
                            budgetConversionNote + tagged.summary(),
                            tagged.card(),
                            tagged.disclaimers());
        }
        if (autoDays) {
            tagged =
                    new Outcome(
                            tagged.ok(),
                            tagged.summary() + "\n用户未给天数，草案按候选自动收敛，天数与日期标为待定。",
                            tagged.card(),
                            tagged.disclaimers());
        }
        if (!capped) {
            return tagged;
        }
        return new Outcome(
                tagged.ok(),
                tagged.summary() + "\n天数与人数已按 1~" + MAX_DAYS + " 的上限夹住，回答时不要重复超出上限的数字。",
                tagged.card(),
                tagged.disclaimers());
    }
}
