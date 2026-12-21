package com.travelassistant.server.service.agent.spi;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 内置服务共用的上下文读取与结果封装，保留原有事实及其证据。 */
final class ProviderMapping {
    private ProviderMapping() {}

    static String brief(String message) {
        if (message == null) {
            return "无详细信息";
        }
        return message.length() > 120 ? message.substring(0, 120) + "…" : message;
    }

    static AgentResult result(
            AgentContext context,
            String advice,
            List<String> unknown,
            List<String> notices,
            List<Fact> extraFacts) {
        List<Fact> facts = new ArrayList<>(facts(context));
        facts.addAll(extraFacts);
        String status = advice == null || advice.isBlank() ? "DEGRADED" : "OK";
        return new AgentResult(status, facts, advice, unknown, notices, new Usage(0L, 0));
    }

    // ---------------------------------------------------------------- 取值

    static Map<String, Object> values(AgentContext context) {
        return context.context() == null ? Map.of() : context.context();
    }

    static List<Fact> facts(AgentContext context) {
        return context.facts() == null ? List.of() : context.facts();
    }

    static String text(Object value) {
        return value instanceof String s ? s : null;
    }

    static Integer integer(Object value) {
        return value instanceof Number n ? n.intValue() : null;
    }
}
