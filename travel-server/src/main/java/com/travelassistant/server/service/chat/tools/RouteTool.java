package com.travelassistant.server.service.chat.tools;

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

public final class RouteTool {
    private final AgentOrchestrator orchestrator;

    public RouteTool(AgentOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    /**
     * 两点之间的路线：走编排层的 {@code ROUTE_ADVICE}，与直接调 {@code /api/agent/invoke} 用的是同一个 Provider、同一套契约校验。
     *
     * <p>只接受景点名。坐标不开放给模型填——模型给不出可靠的经纬度， 让它填坐标等于给它一个编造数字的机会；知识库里的坐标由 Provider 自己查。
     */
    public Outcome routePlan(JsonNode args) {
        String origin = text(args, "origin");
        String destination = text(args, "destination");
        if (origin == null || destination == null) {
            return new Outcome(false, "缺少起点或终点景点名。", null);
        }
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("origin", origin);
        context.put("destination", destination);
        String mode = text(args, "mode");
        if (mode != null && !mode.isBlank()) {
            context.put("mode", mode.strip());
        }
        String city = text(args, "city");
        if (city != null && !city.isBlank()) {
            context.put("city", city.strip());
        }
        DispatchOutcome outcome =
                orchestrator.dispatch(new DispatchRequest("ROUTE_ADVICE", context, Map.of()));
        Map<String, Object> value = firstFactOf(outcome, "ROUTE");
        if (value == null) {
            String why =
                    outcome.result() == null || outcome.result().notices().isEmpty()
                            ? "编排层没有给出原因"
                            : outcome.result().notices().get(0);
            return new Outcome(
                    false,
                    origin
                            + " → "
                            + destination
                            + " 的路线没算出来："
                            + why
                            + "。不要编造距离与耗时，可以如实说明没查到，建议以地图 App 为准。",
                    null);
        }
        StringBuilder sb = new StringBuilder();
        sb.append(value.get("origin"))
                .append(" → ")
                .append(value.get("destination"))
                .append("，")
                .append(value.get("modeLabel"))
                .append("：")
                .append(value.get("distanceText"))
                .append("，约 ")
                .append(value.get("durationText"))
                .append("。");
        Object rawSteps = value.get("steps");
        if (rawSteps instanceof List<?> list && !list.isEmpty()) {
            sb.append("\n主要路段：");
            int shown = 0;
            for (Object item : list) {
                if (shown >= 5) {
                    break;
                }
                if (item instanceof Map<?, ?> step) {
                    Object instruction = step.get("instruction");
                    Object road = step.get("road");
                    Object distance = step.get("distanceMeters");
                    if (instruction == null) {
                        continue;
                    }
                    sb.append("\n- ").append(instruction);
                    if (road != null && !String.valueOf(road).isBlank()) {
                        sb.append("（").append(road).append("）");
                    }
                    if (distance instanceof Number n) {
                        sb.append(" 约 ").append(n.intValue()).append(" 米");
                    }
                    shown++;
                }
            }
        }
        return new Outcome(
                        true,
                        cut(sb.toString()),
                        new Card("route", null, withoutCategory(value)),
                        List.of("ROUTE_ESTIMATE"))
                .plusDisclaimers(providerCodes(outcome));
    }
}
