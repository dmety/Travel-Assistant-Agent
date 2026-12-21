package com.travelassistant.server.service.chat.tools;

import static com.travelassistant.server.service.chat.ChatTools.Arguments.text;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.cut;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.firstFactOf;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.firstNotice;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.providerCodes;

import com.fasterxml.jackson.databind.JsonNode;
import com.travelassistant.server.service.agent.orchestration.AgentEnvelope;
import com.travelassistant.server.service.agent.orchestration.AgentOrchestrator;
import com.travelassistant.server.service.agent.orchestration.DispatchOutcome;
import com.travelassistant.server.service.agent.orchestration.DispatchRequest;
import com.travelassistant.server.service.agent.vote.JudgeProviderConfiguration;
import com.travelassistant.server.service.chat.ChatTools.Card;
import com.travelassistant.server.service.chat.ChatTools.Outcome;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TicketTool {
    private final AgentOrchestrator orchestrator;

    public TicketTool(AgentOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    /**
     * 票务子 Agent：一句话原话直接交给 {@code builtin.ticket}。缺什么条件由 Provider 的 questions
     * 说清，工具摘要原样转述，不替用户猜年龄与学生资格。
     *
     * <p>注意 {@code builtin.ticket} 在 questions 非空时按契约返回 DEGRADED（advice 为空）， 但 fact 与 notices
     * 里的购票规则仍然有效——工具层有结构化计数就视为可用， 并把规则提示带给模型，否则「旺季、学生优惠」这些真实信息就被状态码埋没了。
     */
    public Outcome ticket(JsonNode args) {
        String message = text(args, "message");
        if (message == null) {
            return new Outcome(false, "缺少 message 参数。把用户的购票原话传过来。", null);
        }
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("message", message);
        DispatchOutcome outcome =
                orchestrator.dispatch(new DispatchRequest("TICKET_ADVICE", context, Map.of()));
        Map<String, Object> value = firstFactOf(outcome, "TICKET");
        if (value == null) {
            return new Outcome(false, "购票建议没拿到：" + firstNotice(outcome) + "。如实告诉用户，不要编票价。", null);
        }
        Map<String, Object> guidance =
                firstFactOf(outcome, JudgeProviderConfiguration.TICKET_GUIDANCE_CATEGORY);
        StringBuilder sb = new StringBuilder("购票建议（provider=" + outcome.providerId() + "）：");
        if (value.get("matchCount") instanceof Number n) {
            sb.append("匹配到 ").append(n.intValue()).append(" 条票务规则；");
        }
        if (value.get("stockVerified") instanceof Boolean b) {
            sb.append("库存").append(b ? "已核验" : "未核验").append("；");
        }
        List<String> notices = outcome.result() == null ? List.of() : outcome.result().notices();
        List<String> rules =
                notices.stream().filter(s -> s != null && !s.contains("票价明细与渠道")).limit(4).toList();
        if (!rules.isEmpty()) {
            sb.append("规则提示：").append(String.join("；", rules)).append("。");
        }
        if (value.get("questionCount") instanceof Number q && q.intValue() > 0) {
            sb.append("还有 ")
                    .append(q.intValue())
                    .append(" 个条件要问用户（按上面缺的问题问），" + "不要猜年龄或资格；票价明细与渠道要用既有购票接口。");
        } else {
            sb.append("条件齐了。票价明细与渠道要用既有购票接口，本工具只给建议。");
        }
        // 票务子 Agent 只给官方入口与方法：链接照实写进摘要，核验声明走结构化 code。
        if (guidance != null
                && guidance.get("channels") instanceof List<?> channels
                && !channels.isEmpty()) {
            sb.append("官方购票入口：");
            for (Object raw : channels.stream().limit(3).toList()) {
                if (raw instanceof Map<?, ?> channel) {
                    sb.append(channel.get("name"))
                            .append(" ")
                            .append(channel.get("url"))
                            .append("；");
                }
            }
            sb.append("方法：").append(guidance.get("method"));
        } else {
            sb.append("没有经核验的官方购票入口，请让用户自行进入景区官方网站或官方公众号，" + "不要编造网址，也不要说「已经买好」。");
        }
        boolean ok = "OK".equals(outcome.status()) || "DEGRADED".equals(outcome.status());
        List<String> codes = new ArrayList<>(providerCodes(outcome));
        if (!Boolean.TRUE.equals(value.get("stockVerified"))) {
            codes.add("NO_REALTIME_STOCK");
        }
        if (guidance != null && guidance.get("channels") instanceof List<?> ch && !ch.isEmpty()) {
            codes.add("OFFICIAL_NOTICE");
        }
        Map<String, Object> envelope =
                new LinkedHashMap<>(AgentEnvelope.view(outcome, orchestrator));
        if (guidance != null) {
            envelope.put("ticketGuidance", guidance);
        }
        return new Outcome(ok, cut(sb.toString()), new Card("envelope", "TICKET_ADVICE", envelope))
                .plusDisclaimers(codes);
    }
}
