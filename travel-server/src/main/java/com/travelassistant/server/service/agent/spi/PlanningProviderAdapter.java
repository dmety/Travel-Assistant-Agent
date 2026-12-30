package com.travelassistant.server.service.agent.spi;

import static com.travelassistant.server.service.agent.spi.ProviderMapping.integer;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.result;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.text;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.values;

import com.travelassistant.server.domain.attraction.Attraction;
import com.travelassistant.server.service.agent.DraftAssembler;
import com.travelassistant.server.service.agent.DraftBudgetEstimate;
import com.travelassistant.server.service.agent.DraftCheck;
import com.travelassistant.server.service.agent.DraftDay;
import com.travelassistant.server.service.agent.DraftQuestion;
import com.travelassistant.server.service.agent.PlanDraft;
import com.travelassistant.server.service.agent.PlanningRequest;
import com.travelassistant.server.service.agent.PlanningService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 将需求转换为规划请求，并将每日安排、天气和预算映射为结构化事实。 */
final class PlanningProviderAdapter {
    private PlanningProviderAdapter() {}

    /**
     * 信封 {@code advice} 只放无数字、无断言的摘要。
     *
     * <p>口径与美食 Provider 一致：模型正文与候选明细走 {@code CONTENT} fact，由前端按 value 渲染； 信封里的 advice
     * 一旦带上票价数字或「免费」「全天开放」这类断言，就会触发 S-03 / S-05 把整条响应判为 CONTRACT_VIOLATION —— 未知信息不能写成确定值，数字必须有
     * facts 出处。
     */
    private static final String SAFE_ADVICE = "已按景区知识库给出候选与逐日草案；票价与开放时间以景区公告为准，模型措辞与明细见结构化内容。";

    static AgentResult invoke(PlanningService service, AgentContext context, ContractRules rules) {
        Map<String, Object> input = values(context);
        // 八个字段全透传：日期丢了就会一直重复问「请填写出发日期」，
        // 前端在补问卡片里点的日期等于白点。
        PlanningRequest request =
                new PlanningRequest(
                        text(input.get("destination")),
                        integer(input.get("days")),
                        strings(input.get("preferences")),
                        decimal(input.get("budget")),
                        text(input.get("currency")),
                        integer(input.get("travelers")),
                        date(input.get("departDate")),
                        date(input.get("returnDate")),
                        input.get("details") == null
                                ? null
                                : new com.fasterxml.jackson.databind.ObjectMapper()
                                        .convertValue(
                                                input.get("details"),
                                                PlanningRequest.Details.class));
        PlanDraft draft = service.plan(request);
        List<String> unknown = new ArrayList<>();
        for (DraftQuestion question : draft.questions()) {
            unknown.add(question.field());
        }
        boolean hasSchedule =
                draft.dailySchedules().stream().anyMatch(day -> !day.items().isEmpty());
        String advice = null;
        if (hasSchedule) {
            advice = SAFE_ADVICE;
        } else if (!draft.candidates().isEmpty()
                || (draft.advice() != null && !draft.advice().isBlank())) {
            advice = "暂未生成逐日安排，请确认目的地和天数，已有建议见结构化内容。";
        }
        return result(
                context,
                advice,
                unknown.stream().limit(rules.limit("maxUnknownFields")).toList(),
                draft.notices().stream().distinct().limit(rules.limit("maxNotices")).toList(),
                List.of(draftSummary(draft)));
    }

    /**
     * 把草案的结构化部分装成一条 {@code CONTENT} fact（与 ticket 的 match-summary 同一套路）。
     *
     * <p>前端走 {@code /api/agent/invoke} 时据此渲染候选景点与逐日安排，不必再回调 {@code /api/agent/plan}
     * 二次调用模型与地图配额。字段名与 plan 接口保持一致 （{@code open_time} 是 Attraction 的 JSON 键），避免前端出现两套解析。
     *
     * <p>事实只搬运已查到的字段，证据统一标 {@code unverified}：票价与开放时间是原文， 不等于官方核验值。
     */
    private static Fact draftSummary(PlanDraft draft) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("category", "PLAN_DRAFT");
        value.put("destination", draft.request().destination());
        value.put(
                "origin",
                draft.request().details() == null ? null : draft.request().details().origin());
        value.put("travelers", draft.request().travelers());
        value.put("days", draft.request().days());
        value.put(
                "departDate",
                draft.request().departDate() == null
                        ? null
                        : draft.request().departDate().toString());
        value.put("effectiveDays", draft.request().effectiveDays());
        // 编排层收敛口径：请求天数与真正排出天数分开给，前端只需一条说明，不铺空天。
        Integer effective = draft.request().effectiveDays();
        int requested = effective == null ? 0 : Math.min(effective, DraftAssembler.MAX_DAYS);
        int rendered =
                draft.guide() == null ? draft.dailySchedules().size() : draft.guide().days().size();
        Map<String, Object> dayScope = new LinkedHashMap<>();
        dayScope.put("requestedDays", requested);
        dayScope.put("renderedDays", rendered);
        dayScope.put("trimmedDays", Math.max(0, requested - rendered));
        value.put("dayScope", dayScope);
        value.put("advice", draft.advice());
        if (draft.guide() != null) {
            value.put("guide", draft.guide());
            value.put("guideText", draft.advice());
        }
        value.put("notices", List.copyOf(draft.notices()));
        value.put("sources", List.copyOf(draft.sources()));

        appendWeather(draft, value);
        appendDraftChecks(draft, value);
        appendSchedule(draft, value);
        DraftBudgetEstimate budget = draft.budgetEstimate();
        if (budget != null) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("currency", budget.currency());
            item.put("budgetLimit", budget.budgetLimit());
            item.put("travelers", budget.travelers());
            item.put("knownTicketSubtotal", budget.knownTicketSubtotal());
            item.put("totalForKnownTickets", budget.totalForKnownTickets());
            item.put("unknownTicketCount", budget.unknownTicketCount());
            item.put("verdict", budget.verdict());
            item.put("message", budget.message());
            value.put("budgetEstimate", item);
        }
        value.put(
                "generatedAt", draft.generatedAt() == null ? null : draft.generatedAt().toString());

        return new Fact(
                "builtin.planning:draft-summary",
                "CONTENT",
                value,
                new Evidence(
                        "KB",
                        "builtin.planning",
                        Evidence.UNVERIFIED,
                        Instant.now(),
                        "规划草案结构化摘要：候选与逐日项来自景点知识库，票价与开放时间未逐条核验"));
    }

    /** 日期按 {@code YYYY-MM-DD} 解析；格式不对按「未提供」处理，交给补问，不报 500。 */
    private static LocalDate date(Object value) {
        String s = text(value);
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(s.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static BigDecimal decimal(Object value) {
        if (value instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return new BigDecimal(s);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static List<String> strings(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (Object item : list) {
            if (item != null) {
                result.add(String.valueOf(item));
            }
        }
        return result;
    }

    private static void appendWeather(PlanDraft draft, Map<String, Object> value) {
        if (draft.weather() != null) {
            Map<String, Object> weather = new LinkedHashMap<>();
            weather.put("city", draft.weather().city());
            weather.put("source", draft.weather().source());
            weather.put("reportTime", draft.weather().reportTime());
            weather.put(
                    "queriedAt",
                    draft.weather().queriedAt() == null
                            ? null
                            : draft.weather().queriedAt().toString());
            List<Map<String, Object>> forecasts = new ArrayList<>();
            draft.weather()
                    .days()
                    .forEach(
                            day -> {
                                Map<String, Object> forecast = new LinkedHashMap<>();
                                forecast.put("date", day.date());
                                forecast.put("dayWeather", day.dayWeather());
                                forecast.put("nightWeather", day.nightWeather());
                                forecast.put("dayTemp", day.dayTemp());
                                forecast.put("nightTemp", day.nightTemp());
                                forecast.put("dayWind", day.dayWind());
                                forecast.put("dayPower", day.dayPower());
                                forecasts.add(forecast);
                            });
            weather.put("days", forecasts);
            value.put("weather", weather);
        }
    }

    private static void appendDraftChecks(PlanDraft draft, Map<String, Object> value) {
        List<Map<String, Object>> questions = new ArrayList<>();
        for (DraftQuestion q : draft.questions()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", q.code());
            item.put("field", q.field());
            item.put("question", q.question());
            item.put("hint", q.hint());
            questions.add(item);
        }
        value.put("questions", questions);

        List<Map<String, Object>> checks = new ArrayList<>();
        for (DraftCheck c : draft.checks()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", c.code());
            item.put("severity", c.severity());
            item.put("field", c.field());
            item.put("message", c.message());
            item.put("suggestion", c.suggestion());
            checks.add(item);
        }
        value.put("checks", checks);
    }

    private static void appendSchedule(PlanDraft draft, Map<String, Object> value) {
        Map<String, Attraction> attractionById = new LinkedHashMap<>();
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (Attraction a : draft.candidates()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", a.id());
            item.put("name", a.name());
            item.put("city", a.city());
            item.put("level", a.level());
            item.put("rating", a.rating());
            item.put("ticket", a.ticket());
            item.put("open_time", a.openTime());
            item.put("address", a.address());
            item.put("source", a.sourceText());
            item.put("ticketStatus", a.ticketStatus());
            item.put("openTimeStatus", a.openTimeStatus());
            item.put("ticketSource", a.ticket() == null ? null : a.fieldSource("ticket"));
            item.put("openTimeSource", a.openTime() == null ? null : a.fieldSource("openTime"));
            item.put("levelSource", a.level() == null ? null : a.sourceText());
            item.put("addressSource", a.address() == null ? null : a.sourceText());
            item.put("retrievedAt", a.retrievedAt());
            item.put("informationUpdatedAt", a.informationUpdatedAt());
            item.put("fieldEvidence", a.fieldEvidence());
            if (a.id() != null) {
                attractionById.put(a.id(), a);
            }
            candidates.add(item);
        }
        value.put("candidates", candidates);

        List<Map<String, Object>> days = new ArrayList<>();
        for (DraftDay day : draft.dailySchedules()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("dayIndex", day.dayIndex());
            item.put("date", day.date() == null ? null : day.date().toString());
            item.put("note", day.note());
            List<Map<String, Object>> items = new ArrayList<>();
            for (DraftDay.Item it : day.items()) {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("attractionId", it.attractionId());
                one.put("name", it.name());
                one.put("city", it.city());
                one.put("source", it.source());
                one.put("ticket", it.ticket());
                one.put("openTime", it.openTime());
                one.put("unknowns", List.copyOf(it.unknowns()));
                Attraction attraction = attractionById.get(it.attractionId());
                if (attraction != null) {
                    one.put("selectionBasis", DraftAssembler.selectionReason(attraction));
                    one.put("level", attraction.level());
                    one.put("address", attraction.address());
                    one.put("description", attraction.description());
                    one.put("ticketStatus", attraction.ticketStatus());
                    one.put("openTimeStatus", attraction.openTimeStatus());
                    one.put(
                            "ticketSource",
                            attraction.ticket() == null ? null : attraction.fieldSource("ticket"));
                    one.put(
                            "openTimeSource",
                            attraction.openTime() == null
                                    ? null
                                    : attraction.fieldSource("openTime"));
                    one.put("retrievedAt", attraction.retrievedAt());
                    one.put("informationUpdatedAt", attraction.informationUpdatedAt());
                    one.put("fieldEvidence", attraction.fieldEvidence());
                }
                items.add(one);
            }
            item.put("items", items);
            days.add(item);
        }
        value.put("dailySchedules", days);
    }
}
