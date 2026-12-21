package com.travelassistant.server.service.agent.spi;

import com.travelassistant.server.repository.AttractionStore;
import com.travelassistant.server.service.agent.DecisionService;
import com.travelassistant.server.service.agent.PlanningService;
import com.travelassistant.server.service.location.LocationService;
import com.travelassistant.server.service.map.MapTools;
import com.travelassistant.server.service.ticket.TicketAssistantService;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 注册六种内置能力。每个适配器负责一种服务的参数解析和响应映射。 */
@Configuration
public class BuiltinProviderConfiguration {

    @Bean
    public AgentProvider builtinPlanning(ContractRules rules, PlanningService planning) {
        return new BuiltinServiceProvider(
                descriptor(rules, "builtin.planning", "PLAN_DRAFT"),
                context -> PlanningProviderAdapter.invoke(planning, context, rules));
    }

    @Bean
    public AgentProvider builtinDecision(ContractRules rules, DecisionService decisions) {
        return new BuiltinServiceProvider(
                descriptor(rules, "builtin.decision", "DECISION_ADVICE"),
                context -> DecisionProviderAdapter.invoke(decisions, context));
    }

    @Bean
    public AgentProvider builtinTicket(ContractRules rules, TicketAssistantService tickets) {
        return new BuiltinServiceProvider(
                descriptor(rules, "builtin.ticket", "TICKET_ADVICE"),
                context -> TicketProviderAdapter.invoke(tickets, context));
    }

    @Bean
    public AgentProvider builtinWeather(ContractRules rules, LocationService location) {
        return new BuiltinServiceProvider(
                descriptor(rules, "builtin.weather", "WEATHER_ADVICE"),
                context -> WeatherProviderAdapter.invoke(location, context));
    }

    @Bean
    public AgentProvider builtinInspiration(
            ContractRules rules, AttractionStore store, MapTools mapTools) {
        return new BuiltinServiceProvider(
                descriptor(rules, "builtin.inspiration", "CONTENT_INSPIRATION"),
                context -> InspirationProviderAdapter.invoke(store, mapTools, context));
    }

    @Bean
    public AgentProvider builtinRoute(
            ContractRules rules, LocationService location, AttractionStore store) {
        return new BuiltinServiceProvider(
                descriptor(rules, "builtin.route", "ROUTE_ADVICE"),
                context -> RouteProviderAdapter.invoke(location, store, context));
    }

    private static AgentDescriptor descriptor(ContractRules rules, String id, String capability) {
        return new AgentDescriptor(
                id,
                "1.0.0",
                rules.contractVersion(),
                Set.of(capability),
                "BEAN",
                "NONE",
                true,
                AgentDescriptor.ACTIVE,
                null);
    }
}
