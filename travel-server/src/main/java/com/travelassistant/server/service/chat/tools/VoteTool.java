package com.travelassistant.server.service.chat.tools;

import static com.travelassistant.server.service.chat.ChatTools.Arguments.decimal;
import static com.travelassistant.server.service.chat.ChatTools.Arguments.number;
import static com.travelassistant.server.service.chat.ChatTools.Arguments.strings;
import static com.travelassistant.server.service.chat.ChatTools.Arguments.text;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.cut;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.service.agent.vote.JudgeProviderConfiguration;
import com.travelassistant.server.service.agent.vote.PlanVoteTally;
import com.travelassistant.server.service.agent.vote.VoteOrchestrator;
import com.travelassistant.server.service.chat.ChatTools.Card;
import com.travelassistant.server.service.chat.ChatTools.Outcome;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class VoteTool {
    private final VoteOrchestrator votes;
    private final ObjectMapper mapper;

    public VoteTool(VoteOrchestrator votes, ObjectMapper mapper) {
        this.votes = votes;
        this.mapper = mapper;
    }

    private static final int MAX_FOOD = 8;

    /**
     * 投票编排：主 Agent 把行程输入交给 {@link VoteOrchestrator}，三位评委 Agent 两轮投票。 这是「多 Agent
     * 协作」的直接入口——模型不需要知道评委是谁，只看到谁胜出、为什么。
     */
    public Outcome votePlan(JsonNode args) {
        String city = text(args, "city");
        if (city == null) {
            return new Outcome(false, "缺少 city 参数。", null);
        }
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("city", city);
        Integer days = number(args, "days", 0) > 0 ? number(args, "days", 0) : null;
        if (days != null) {
            context.put("days", days);
        }
        Integer travelers = number(args, "travelers", 0) > 0 ? number(args, "travelers", 0) : null;
        if (travelers != null) {
            context.put("travelers", travelers);
        }
        double budget = decimal(args, "budget", 0);
        if (budget > 0) {
            context.put("budget", budget);
            // 评委第一轮的公开事实用的是 budgetCny 字段（字符串）
            context.put(
                    "budgetCny",
                    java.math.BigDecimal.valueOf(budget).stripTrailingZeros().toPlainString()
                            + " 元");
        }
        List<String> prefs = strings(args, "preferences");
        if (!prefs.isEmpty()) {
            context.put("preferences", prefs);
        }
        if (args.has(JudgeProviderConfiguration.COLLECTED_CARDS_KEY)) {
            context.put(
                    JudgeProviderConfiguration.COLLECTED_CARDS_KEY,
                    mapper.convertValue(
                            args.get(JudgeProviderConfiguration.COLLECTED_CARDS_KEY), List.class));
        }
        VoteOrchestrator.VoteRun run =
                votes.vote(
                        new VoteOrchestrator.VoteRequest(
                                "DECISION_ADVICE", context, Map.of(), List.of()));
        boolean ok = "OK".equals(run.status());
        StringBuilder sb =
                new StringBuilder(
                        "两轮投票完成（评委："
                                + String.join("、", run.judges())
                                + "，候选来自 "
                                + run.candidateSource()
                                + "）：");
        PlanVoteTally.VoteOutcome tally = run.outcome();
        if (tally != null && tally.winner() != null) {
            sb.append("胜出方案 ").append(tally.winner());
            if (tally.ranking() != null && !tally.ranking().isEmpty()) {
                PlanVoteTally.Ranking top = tally.ranking().get(0);
                sb.append("（加权 ")
                        .append(top.score())
                        .append("，")
                        .append(top.voterCount())
                        .append(" 位评委有效票）");
            }
        } else {
            sb.append("没有产生可推荐方案——").append(String.join("；", run.notices()));
        }
        Map<String, Object> draft = run.draft() == null ? Map.of() : run.draft();
        if (!draft.isEmpty()) {
            sb.append("。主 Agent 汇总 ")
                    .append(run.collectedFactCount())
                    .append(" 条子 Agent 事实整理出草案（")
                    .append(draft.get("destination"))
                    .append(" ")
                    .append(draft.get("days"))
                    .append(" 天）：");
            appendDraftSummary(sb, draft);
        }
        // 投票没产生胜者时 winner 是 null：Map.of 不收 null 值，改用 LinkedHashMap
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("plans", run.plans() == null ? List.of() : run.plans());
        card.put("winner", tally == null ? null : tally.winner());
        card.put("ranking", tally == null ? List.of() : tally.ranking());
        card.put("notices", run.notices() == null ? List.of() : run.notices());
        card.put("draft", draft);
        card.put("collectedFactCount", run.collectedFactCount());
        return new Outcome(
                ok,
                cut(sb.toString()),
                new Card("vote", "DECISION_ADVICE", card),
                ok ? List.of("HOT_UNRANKED") : List.of());
    }

    /** 摘要里只带有内容的天与购票方式，收敛掉的天一句话交代，模型不必凭记忆补草案。 */
    private static void appendDraftSummary(StringBuilder sb, Map<String, Object> draft) {
        if (draft.get("dailySchedules") instanceof List<?> days) {
            for (Object raw : days) {
                if (!(raw instanceof Map<?, ?> day)
                        || !(day.get("items") instanceof List<?> list)
                        || list.isEmpty()) {
                    continue;
                }
                String items =
                        String.join("、", list.stream().limit(3).map(String::valueOf).toList());
                sb.append("D").append(day.get("day")).append(" ").append(items).append("；");
            }
        }
        if (draft.get("dayScope") instanceof Map<?, ?> scope
                && scope.get("trimmedDays") instanceof Number trimmed
                && trimmed.intValue() > 0) {
            sb.append("另有 ").append(trimmed.intValue()).append(" 天没有可查景点，未硬凑空天，不要补景点；");
        }
        if (draft.get("ticketGuidance") instanceof Map<?, ?> guidance
                && guidance.get("channels") instanceof List<?> channels
                && !channels.isEmpty()) {
            sb.append("购票方式：");
            for (Object raw : channels.stream().limit(2).toList()) {
                if (raw instanceof Map<?, ?> channel) {
                    sb.append(channel.get("name"))
                            .append(" ")
                            .append(channel.get("url"))
                            .append("；");
                }
            }
        }
    }

    private static String namesFromRows(List<Map<String, Object>> rows) {
        List<String> names = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object name = row.get("name");
            if (name != null && !String.valueOf(name).isBlank()) {
                names.add(String.valueOf(name));
            }
        }
        return names.isEmpty() ? "无" : String.join("、", names.stream().limit(MAX_FOOD).toList());
    }
}
