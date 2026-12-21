package com.travelassistant.server.service.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.travelassistant.server.service.intent.ConversationState;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 负责会话与工具参数之间的转换。保留用户明确指定的条件，避免旧参数覆盖本轮需求。 */
final class PlanningArguments {
    private final ObjectMapper mapper;

    PlanningArguments(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** 从工具参数里记下这一轮确认了什么，供下一轮沿用。参数不合法就原样返回。 */
    ConversationState track(ConversationState state, String tool, String rawArgs) {
        JsonNode args;
        try {
            args = mapper.readTree(rawArgs == null || rawArgs.isBlank() ? "{}" : rawArgs);
        } catch (Exception e) {
            return state;
        }
        if (args == null || !args.isObject()) {
            return state;
        }
        String city = args.path("city").asText("");
        if (city.isBlank()) {
            city = args.path("name").asText("");
        }
        if (!city.isBlank()) {
            state =
                    new ConversationState(
                            city,
                            state.days(),
                            state.travelers(),
                            state.budget(),
                            state.preferences(),
                            state.planning());
        }
        if (!"draft_itinerary".equals(tool)) {
            return state;
        }
        Integer days = args.path("days").asInt(0) > 0 ? args.path("days").asInt() : null;
        Integer travelers =
                args.path("travelers").asInt(0) > 0 ? args.path("travelers").asInt() : null;
        BigDecimal budget =
                args.path("budget").isNumber() ? args.path("budget").decimalValue() : null;
        Set<String> prefs = new LinkedHashSet<>(state.preferences());
        JsonNode rawPrefs = args.path("preferences");
        if (rawPrefs.isArray()) {
            rawPrefs.forEach(
                    item -> {
                        String value = item.asText("").strip();
                        if (!value.isEmpty()) {
                            prefs.add(value);
                        }
                    });
        }
        return new ConversationState(
                state.city(),
                days == null ? state.days() : days,
                travelers == null ? state.travelers() : travelers,
                budget == null ? state.budget() : budget,
                List.copyOf(prefs),
                mergePlanning(state.planning(), args));
    }

    private Map<String, Object> mergePlanning(Map<String, Object> old, JsonNode args) {
        Map<String, Object> merged = new LinkedHashMap<>(old);
        for (String key : List.of("departDate", "returnDate")) {
            if (args.has(key)) {
                merged.put(key, args.get(key).asText());
            }
        }
        if (args.path("details").isObject()) {
            Map<String, Object> details = new LinkedHashMap<>();
            if (old.get("details") instanceof Map<?, ?> prior) {
                prior.forEach((k, v) -> details.put(String.valueOf(k), v));
            }
            args.get("details")
                    .fields()
                    .forEachRemaining(
                            e ->
                                    details.put(
                                            e.getKey(),
                                            mapper.convertValue(e.getValue(), Object.class)));
            merged.put("details", details);
        }
        return merged;
    }

    String inheritPlanning(String raw, ConversationState state) {
        try {
            ObjectNode args = (ObjectNode) mapper.readTree(raw);
            if (Boolean.TRUE.equals(state.planning().get("_structured")) && state.city() != null) {
                args.put("city", state.city());
            }
            boolean same =
                    !args.hasNonNull("city") || args.path("city").asText().equals(state.city());
            if (!args.hasNonNull("city") && state.city() != null) {
                args.put("city", state.city());
            }
            if (!args.hasNonNull("days") && state.days() != null) {
                args.put("days", state.days());
            }
            if (!args.hasNonNull("travelers") && state.travelers() != null) {
                args.put("travelers", state.travelers());
            }
            if (!args.hasNonNull("budget") && state.budget() != null) {
                args.put("budget", state.budget());
            }
            if (!args.has("preferences")) {
                args.set("preferences", mapper.valueToTree(state.preferences()));
            }
            if (same) {
                inheritTripDetails(state, args);
            }
            return mapper.writeValueAsString(args);
        } catch (Exception ignored) {
            return raw;
        }
    }

    private void inheritTripDetails(ConversationState state, ObjectNode args) {
        Map<String, Object> merged = mergePlanning(state.planning(), args);
        boolean changed =
                args.has("travelers")
                                && state.travelers() != null
                                && args.path("travelers").asInt() != state.travelers()
                        || args.has("days")
                                && state.days() != null
                                && args.path("days").asInt() != state.days();
        for (String key : List.of("departDate", "returnDate")) {
            if (args.has(key)
                    && state.planning().containsKey(key)
                    && !args.path(key).asText().equals(state.planning().get(key))) {
                changed = true;
            }
        }
        if (args.path("details").has("hotel")) {
            changed = true;
        }
        invalidateChangedCosts(merged, args, changed);
        merged.forEach(
                (k, v) -> {
                    if (!k.startsWith("_") && !k.equals("weatherRequest")) {
                        args.set(k, mapper.valueToTree(v));
                    }
                });
        if (Boolean.TRUE.equals(state.planning().get("_structured"))) {
            // 已提取的用户需求优先于模型传入的不完整工具参数。
            if (state.days() != null) {
                args.put("days", state.days());
            }
            if (state.travelers() != null) {
                args.put("travelers", state.travelers());
            }
            if (state.budget() != null) {
                args.put("budget", state.budget());
            }
            args.set("preferences", mapper.valueToTree(state.preferences()));
            for (String key : List.of("departDate", "returnDate")) {
                if (state.planning().containsKey(key)) {
                    args.set(key, mapper.valueToTree(state.planning().get(key)));
                }
            }
            if (state.planning().get("details") instanceof Map<?, ?> saved) {
                ObjectNode detail = mapper.createObjectNode();
                saved.forEach((k, v) -> detail.set(k.toString(), mapper.valueToTree(v)));
                args.set("details", detail);
            }
        }
    }

    /** 日期、人数或住宿变动时重新核对全部费用。只改交通时保留其他已确认金额。 */
    private static void invalidateChangedCosts(
            Map<String, Object> merged, ObjectNode args, boolean itineraryChanged) {
        JsonNode patch = args.path("details");
        if (patch.has("confirmedGroupCosts")
                || !(merged.get("details") instanceof Map<?, ?> previous)) {
            return;
        }
        boolean transportChanged =
                List.of("transportMode", "vehicles", "origin", "originCity", "arrivalCity").stream()
                        .anyMatch(patch::has);
        if (!itineraryChanged && !transportChanged) {
            return;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        previous.forEach((key, value) -> details.put(String.valueOf(key), value));
        if (itineraryChanged) {
            details.put("confirmedGroupCosts", Map.of());
        } else if (details.get("confirmedGroupCosts") instanceof Map<?, ?> amounts) {
            Map<String, Object> retained = new LinkedHashMap<>();
            amounts.forEach(
                    (key, value) -> {
                        String id = String.valueOf(key);
                        if (!id.startsWith("intercity-")
                                && !id.matches(
                                        "D[0-9]+-(?:transfer-.*|hotel-out.*|hotel-back.*|local.*)")) {
                            retained.put(id, value);
                        }
                    });
            details.put("confirmedGroupCosts", retained);
        }
        merged.put("details", details);
    }
}
