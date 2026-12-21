package com.travelassistant.server.service.agent.spi;

import static com.travelassistant.server.service.agent.spi.ProviderMapping.result;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.text;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.values;

import com.travelassistant.server.domain.ticket.TicketAdvice;
import com.travelassistant.server.domain.ticket.TicketChannel;
import com.travelassistant.server.service.agent.vote.JudgeProviderConfiguration;
import com.travelassistant.server.service.ticket.TicketAssistantService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 将购票需求交给票务服务，返回规则匹配结果和待确认条件。 */
final class TicketProviderAdapter {
    private TicketProviderAdapter() {}

    static AgentResult invoke(TicketAssistantService service, AgentContext context) {
        Map<String, Object> input = values(context);
        TicketAssistantService.Request request =
                new TicketAssistantService.Request(
                        text(input.get("message")),
                        null,
                        text(input.get("itineraryId")),
                        text(input.get("activityId")));
        TicketAssistantService.Result outcome = service.advise(request, text(input.get("user")));
        List<String> questions = outcome.questions() == null ? List.of() : outcome.questions();
        List<String> notices =
                new ArrayList<>(outcome.notices() == null ? List.of() : outcome.notices());
        notices.add("票价明细与渠道请使用既有购票接口，本响应只带结构化计数");
        int matches = outcome.matches() == null ? 0 : outcome.matches().size();
        Map<String, Object> value = new LinkedHashMap<>();
        // 与美食/天气/灵感同一套路：主 Agent 的工具按 category 捧 fact
        value.put("category", "TICKET");
        value.put("matchCount", matches);
        value.put("questionCount", questions.size());
        value.put("stockVerified", outcome.stockVerified());
        List<Fact> extra = new ArrayList<>();
        extra.add(
                new Fact(
                        "builtin.ticket:match-summary",
                        "CONTENT",
                        value,
                        new Evidence(
                                "TICKET_RULE",
                                "builtin.ticket",
                                Evidence.UNVERIFIED,
                                Instant.now(),
                                "购票规则匹配结果计数")));

        // 票务子 Agent 的唯一职责是给官方入口与方法：URL 只能进 fact value，绝不能进 advice
        // （契约 S-04 禁止 advice 出现链接）。没有经核验入口就如实不给，不生成猜测链接。
        TicketAdvice guidance = outcome.channels();
        if (guidance != null && !guidance.channels().isEmpty()) {
            List<Map<String, Object>> channels = new ArrayList<>();
            for (TicketChannel channel : guidance.channels()) {
                if (!channel.usable()) {
                    continue;
                }
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("name", channel.channelName());
                one.put("url", channel.officialUrl());
                one.put("attraction", channel.attractionName());
                one.put("rules", channel.rules());
                one.put("note", channel.note());
                one.put(
                        "verifiedAt",
                        channel.verifiedAt() == null ? null : channel.verifiedAt().toString());
                channels.add(one);
            }
            if (!channels.isEmpty()) {
                Map<String, Object> guidanceValue = new LinkedHashMap<>();
                guidanceValue.put("category", JudgeProviderConfiguration.TICKET_GUIDANCE_CATEGORY);
                guidanceValue.put("method", JudgeProviderConfiguration.TICKET_METHOD);
                guidanceValue.put("channels", List.copyOf(channels));
                guidanceValue.put("stockVerified", false);
                guidanceValue.put("notice", guidance.notice());
                extra.add(
                        new Fact(
                                "builtin.ticket:guidance",
                                "CONTENT",
                                guidanceValue,
                                new Evidence(
                                        "TICKET_RULE",
                                        "builtin.ticket",
                                        Evidence.UNVERIFIED,
                                        Instant.now(),
                                        "人工核验的官方购票入口快照")));
            }
        }
        String advice = questions.isEmpty() ? "已按当前条件整理购票建议，请核对结构化计数与既有购票接口" : null;
        return result(context, advice, questions, notices, extra);
    }
}
