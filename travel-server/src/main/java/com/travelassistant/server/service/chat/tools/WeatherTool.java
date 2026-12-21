package com.travelassistant.server.service.chat.tools;

import static com.travelassistant.server.service.chat.ChatTools.Arguments.number;
import static com.travelassistant.server.service.chat.ChatTools.Arguments.text;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.cut;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.firstFactOf;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.providerCodes;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.withoutCategory;

import com.fasterxml.jackson.databind.JsonNode;
import com.travelassistant.server.service.agent.orchestration.AgentOrchestrator;
import com.travelassistant.server.service.agent.orchestration.DispatchOutcome;
import com.travelassistant.server.service.agent.orchestration.DispatchRequest;
import com.travelassistant.server.service.chat.ChatTools.Card;
import com.travelassistant.server.service.chat.ChatTools.Outcome;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class WeatherTool {
    private final AgentOrchestrator orchestrator;

    public WeatherTool(AgentOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    /**
     * 天气走编排层的 {@code builtin.weather} 子 Agent：与其余能力同一入口、同一契约校验。 fact value 与 {@code WeatherResult}
     * 的 JSON 字段一致，前端天气渲染器零改动。
     */
    public Outcome weather(JsonNode args) {
        String city = text(args, "city");
        if (city == null) {
            return new Outcome(false, "缺少 city 参数。", null);
        }
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("city", city);
        Integer days = number(args, "days", 0);
        if (days > 0) {
            context.put("days", Math.min(days, 4));
        }
        DispatchOutcome outcome =
                orchestrator.dispatch(new DispatchRequest("WEATHER_ADVICE", context, Map.of()));
        Map<String, Object> value = firstFactOf(outcome, "WEATHER");
        if (value == null) {
            String why =
                    outcome.result() == null || outcome.result().notices().isEmpty()
                            ? "编排层没有给出原因"
                            : outcome.result().notices().get(0);
            return new Outcome(false, city + " 的天气没查到：" + why + "。不要编造天气，可以如实告诉用户这次没查到。", null);
        }
        StringBuilder sb =
                new StringBuilder(
                        value.get("city") + " 天气预报（发布时间 " + value.get("reportTime") + "）：\n");
        Object rawDays = value.get("days");
        int shown = 0;
        if (rawDays instanceof List<?> list) {
            int limit = days > 0 ? Math.min(days, 4) : list.size();
            for (Object item : list) {
                if (shown >= limit) {
                    break;
                }
                if (item instanceof Map<?, ?> d) {
                    sb.append("- ")
                            .append(d.get("date"))
                            .append("｜白天 ")
                            .append(d.get("dayWeather"))
                            .append(' ')
                            .append(d.get("dayTemp"))
                            .append("℃")
                            .append("｜夜间 ")
                            .append(d.get("nightWeather"))
                            .append(' ')
                            .append(d.get("nightTemp"))
                            .append("℃")
                            .append("｜")
                            .append(d.get("dayWind"))
                            .append(' ')
                            .append(d.get("dayPower"))
                            .append(" 级\n");
                    shown++;
                }
            }
        }
        return new Outcome(
                        true,
                        cut(sb.toString()),
                        new Card("weather", null, withoutCategory(value)),
                        List.of("FORECAST_NOT_REALTIME"))
                .plusDisclaimers(providerCodes(outcome));
    }
}
