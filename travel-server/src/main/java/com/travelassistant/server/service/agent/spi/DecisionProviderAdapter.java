package com.travelassistant.server.service.agent.spi;

import static com.travelassistant.server.service.agent.spi.ProviderMapping.facts;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.integer;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.result;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.text;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.values;

import com.travelassistant.server.service.agent.DecisionReport;
import com.travelassistant.server.service.agent.DecisionRequest;
import com.travelassistant.server.service.agent.DecisionService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 点评需显式提供用户身份和行程编号，不能用用户哈希代替用户名。 */
final class DecisionProviderAdapter {
    private DecisionProviderAdapter() {}

    static AgentResult invoke(DecisionService service, AgentContext context) {
        Map<String, Object> input = values(context);
        String itineraryId = text(input.get("itineraryId"));
        String user = text(input.get("user"));
        if (itineraryId == null || itineraryId.isBlank() || user == null || user.isBlank()) {
            return AgentResult.refused(
                    facts(context),
                    List.of("itineraryId", "user"),
                    "决策建议需要真实用户身份与行程 id，AgentContext 的 userIdHash 不能冒充 user");
        }
        Boolean includeWeather = input.get("includeWeather") instanceof Boolean b ? b : null;
        DecisionRequest request =
                new DecisionRequest(integer(input.get("travelers")), includeWeather);
        DecisionReport report = service.review(itineraryId, user, request);
        List<String> unknown = new ArrayList<>();
        for (DecisionReport.Risk risk : report.risks()) {
            if ("HIGH".equals(risk.severity())) {
                unknown.add(risk.code());
            }
        }
        return result(context, report.advice(), unknown, report.notices(), List.of());
    }
}
