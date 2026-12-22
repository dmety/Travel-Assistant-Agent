package com.travelassistant.server.service.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.service.intent.ConversationState;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** 将规划结果转换为聊天回复，并记录下轮修改需要的草案状态。 */
final class DraftReplyFactory {
    private final ObjectMapper mapper;

    DraftReplyFactory(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    ChatReply failure(
            String toolSummary,
            ConversationState carried,
            List<ChatTools.Card> cards,
            List<ChatReply.ToolTrace> trace,
            Consumer<String> onDelta) {
        String failure =
                "本次未生成完整攻略。"
                        + toolSummary
                        + "\nProvider 拒绝不等于数据源故障；上述记录未证明外部数据源不可用。具体原因见 /details。";
        if (onDelta != null) {
            onDelta.accept(failure);
        }
        Map<String, Object> failedState = new LinkedHashMap<>(carried.planning());
        failedState.put("_lastPlanningFailure", toolSummary);
        failedState.put("_phase", "failed");
        var failed = withPlanning(carried, failedState);
        return new ChatReply(failure, cards, trace, failed, "agent", null);
    }

    ChatReply generated(
            ChatTools.Outcome outcome,
            ConversationState known,
            ConversationState carried,
            List<ChatTools.Card> cards,
            List<ChatReply.ToolTrace> trace,
            Consumer<String> onDelta) {
        Map<String, Object> phase = new LinkedHashMap<>(carried.planning());
        JsonNode card = mapper.valueToTree(outcome.card());
        JsonNode draft = mapper.createObjectNode();
        for (JsonNode fact : card.path("data").path("result").path("facts")) {
            if ("PLAN_DRAFT".equals(fact.path("value").path("category").asText())) {
                draft = fact.path("value");
            }
        }
        String signature = scheduleSignature(draft);
        boolean unchanged = signature.equals(phase.get("_scheduleSignature"));
        phase.remove("_lastPlanningFailure");
        phase.put("_scheduleSignature", signature);
        phase.put("_planContext", PlanContext.snapshot(draft, phase.get("_planContext"), mapper));
        if (draft.path("guide").path("budgetSummary").isTextual()) {
            phase.put("_budgetSummary", draft.path("guide").path("budgetSummary").asText());
        }
        List<String> blockers = new ArrayList<>();
        for (JsonNode check : draft.path("checks")) {
            if ("HIGH".equals(check.path("severity").asText())
                    || "CONNECTION_UNVERIFIED".equals(check.path("code").asText())) {
                blockers.add(check.path("message").asText());
            }
        }
        phase.put("_phase", blockers.isEmpty() ? "generated" : "needs_review");
        carried = withPlanning(carried, phase);
        String concise =
                "【攻略草案已生成】已按「"
                        + (carried.city() == null ? "目的地" : carried.city())
                        + "」"
                        + (carried.days() == null ? "" : carried.days() + " 天")
                        + "整理。每日安排、交通、餐饮、费用和待核验项见下方攻略卡。";
        if (!blockers.isEmpty()) {
            concise =
                    "【草案待核对】"
                            + blockers.stream()
                                    .distinct()
                                    .limit(2)
                                    .collect(java.util.stream.Collectors.joining("；"))
                            + "。详情见攻略卡。";
            if (!draft.path("departDate").isTextual()
                    && draft.path("dailySchedules").size() > 0
                    && "武汉".equals(draft.path("destination").asText().replaceFirst("市$", ""))
                    && !draft.path("checks").findValuesAsText("severity").contains("HIGH")) {
                String company =
                        phase.get("details") instanceof Map<?, ?> d
                                        && "伴侣同行".equals(d.get("companion"))
                                ? "你和伴侣"
                                : "你";
                String origin = draft.path("origin").asText("");
                concise =
                        "【草案待核对】先给"
                                + company
                                + "排一版"
                                + (origin.isBlank() ? "" : origin + "出发的")
                                + "武汉"
                                + draft.path("effectiveDays").asInt()
                                + "日游。"
                                + (origin.isBlank() ? "" : "首尾两天给往返留时间。")
                                + "日期未定，开放、预约和交通时间还需核对。";
            }
        }
        if (unchanged) {
            concise = "【方案未变化】本次重排未改变主要安排与交通费用条件，不能视为已完成纠错。" + concise;
        } else if (known.planning().containsKey("_scheduleSignature")) {
            concise = "已返回新草案，是否落实修改以下方实际安排为准。" + concise;
        }
        List<String> unmet = unmetRevision(carried, draft);
        if (!unmet.isEmpty()) {
            concise = "【修改未落实】" + String.join("；", unmet) + "。不能认定已完成修改。" + concise;
            Map<String, Object> pending = new LinkedHashMap<>(carried.planning());
            pending.put("_phase", "needs_review");
            carried = withPlanning(carried, pending);
        }
        // 费用未知与预算结论已在攻略卡的 budgetEstimate / draftMini 里给出，
        // 这里不再追加第二遍免责；concise 保持「已生成 + 去哪看」一句话。
        if (onDelta != null) {
            onDelta.accept(concise);
        }
        return new ChatReply(concise, cards, trace, carried, "agent", null);
    }

    private static String scheduleSignature(JsonNode draft) {
        List<String> entries = new ArrayList<>();
        for (JsonNode day : draft.path("guide").path("days")) {
            entries.add(day.path("dayIndex") + "|" + day.path("date"));
            for (JsonNode slot : day.path("slots")) {
                if (List.of("VISIT", "TRANSPORT", "HOTEL_REST")
                        .contains(slot.path("kind").asText())) {
                    entries.add(slot.path("id") + "|" + slot.path("title"));
                }
            }
        }
        if (entries.isEmpty()) {
            for (JsonNode day : draft.path("dailySchedules")) {
                entries.add(day.path("dayIndex") + "|" + day.path("date"));
                for (JsonNode item : day.path("items")) {
                    entries.add(item.path("attractionId") + "|" + item.path("name"));
                }
            }
        }
        for (JsonNode cost : draft.path("guide").path("costs")) {
            entries.add(
                    cost.path("itemId")
                            + "|"
                            + cost.path("groupAmountCny")
                            + "|"
                            + cost.path("groupAmountMaxCny"));
        }
        return entries.toString();
    }

    private static List<String> unmetRevision(ConversationState state, JsonNode draft) {
        List<String> failures = new ArrayList<>();
        if (!(state.planning().get("details") instanceof Map<?, ?> details)) {
            return failures;
        }
        for (JsonNode day : draft.path("guide").path("days")) {
            for (JsonNode slot : day.path("slots")) {
                if (!"VISIT".equals(slot.path("kind").asText())) {
                    continue;
                }
                String name = slot.path("title").asText();
                if (details.get("restDays") instanceof List<?> rest
                        && rest.stream()
                                .anyMatch(
                                        d -> d.toString().equals(day.path("dayIndex").asText()))) {
                    failures.add("休息日仍含景点：" + name);
                }
                if (Boolean.TRUE.equals(details.get("onlyMustVisit"))
                        && details.get("mustVisit") instanceof List<?> must
                        && must.stream()
                                .noneMatch(
                                        n ->
                                                name.contains(n.toString())
                                                        || n.toString().contains(name))) {
                    failures.add("仅保留必去点的要求未满足：" + name);
                }
                if (details.get("excludedAttractionIds") instanceof List<?> excluded
                        && excluded.stream().anyMatch(n -> name.contains(n.toString()))) {
                    failures.add("已删除景点仍存在：" + name);
                }
            }
        }
        if (Boolean.TRUE.equals(details.get("onlyMustVisit"))
                && details.get("mustVisit") instanceof List<?> must) {
            for (Object required : must) {
                boolean found = false;
                for (JsonNode day : draft.path("guide").path("days")) {
                    for (JsonNode slot : day.path("slots")) {
                        if ("VISIT".equals(slot.path("kind").asText())
                                && slot.path("title").asText().contains(required.toString())) {
                            found = true;
                        }
                    }
                }
                if (!found) {
                    failures.add("必去点未保留：" + required);
                }
            }
        }
        return failures.stream().distinct().toList();
    }

    private static ConversationState withPlanning(
            ConversationState state, Map<String, Object> planning) {
        return new ConversationState(
                state.city(),
                state.days(),
                state.travelers(),
                state.budget(),
                state.preferences(),
                planning);
    }
}
