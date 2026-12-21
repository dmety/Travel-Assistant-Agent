package com.travelassistant.server.service.agent.food;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.infrastructure.geo.CoordinateTransforms;
import com.travelassistant.server.infrastructure.geo.CoordinateTransforms.LatLon;
import com.travelassistant.server.service.agent.spi.AgentContext;
import com.travelassistant.server.service.agent.spi.Fact;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 在智能体入口统一转换坐标和选项。未指定半径允许扩圈，明确指定时只查一次。 */
record FoodRequest(
        String city,
        Double requestedRadius,
        Double budget,
        String mealSlot,
        Set<String> dietary,
        boolean dietarySpecified,
        boolean showReviews,
        boolean showReasons,
        boolean includeInspiration,
        boolean includeChains,
        List<LatLon> centers,
        List<String> notices) {
    private static final ObjectMapper JSON = new ObjectMapper();

    static FoodRequest from(AgentContext context) {
        Map<String, Object> input = context.context() == null ? Map.of() : context.context();
        List<String> notices = new ArrayList<>();
        List<Fact> anchors = context.facts() == null ? List.of() : context.facts();

        List<LatLon> centers = gcjAnchors(anchors, notices);
        return new FoodRequest(
                text(input.get("city")),
                number(input.get("radiusMeters")),
                number(input.get("budgetCny")),
                text(input.get("mealSlot")),
                java.util.Collections.unmodifiableSet(new java.util.TreeSet<>(dietaryFlags(input))),
                input.get("dietaryFlags") instanceof List<?>,
                flag(input, "showReviews", true),
                flag(input, "showReasons", true),
                flag(input, "includeInspiration", true),
                flag(input, "includeChains", false),
                List.copyOf(centers),
                List.copyOf(notices));
    }

    /** 坐标顺序影响检索中心。缓存键只保留摘要，不保存原始忌口或坐标。 */
    String fingerprint() {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(JSON.writeValueAsBytes(this)));
        } catch (java.security.NoSuchAlgorithmException
                | com.fasterxml.jackson.core.JsonProcessingException unavailable) {
            return null;
        }
    }

    private static List<LatLon> gcjAnchors(List<Fact> facts, List<String> notices) {
        List<LatLon> centers = new ArrayList<>();
        int skipped = 0;
        for (Fact fact : facts) {
            if (!"ATTRACTION".equals(fact.type())) {
                continue;
            }
            Map<String, Object> value = fact.value();
            Double lat = number(value.get("lat"));
            Double lon = number(value.get("lon"));
            String crs = text(value.get("coordinateSystem"));
            LatLon converted =
                    lat == null || lon == null ? null : CoordinateTransforms.toGcj02(lat, lon, crs);
            if (converted == null) {
                skipped++;
            } else {
                centers.add(converted);
            }
        }
        if (skipped > 0) {
            notices.add("部分锚点坐标系标签缺失或无法识别，已跳过，不猜坐标系");
        }
        return centers;
    }

    List<String> missingChoices() {
        List<String> missing = new ArrayList<>();
        if (budget == null) {
            missing.add("budgetCny");
        }
        if (mealSlot == null) {
            missing.add("mealSlot");
        }
        if (!dietarySpecified) {
            missing.add("dietaryFlags");
        }
        return missing;
    }

    int radius() {
        Double value = requestedRadius;
        if (value == null) {
            return 1000;
        }
        int meters = value.intValue();
        int[] levels = {500, 1000, 3000};
        int best = levels[0];
        for (int level : levels) {
            if (Math.abs(level - meters) < Math.abs(best - meters)) {
                best = level;
            }
        }
        return best;
    }

    private static Set<String> dietaryFlags(Map<String, Object> input) {
        if (!(input.get("dietaryFlags") instanceof List<?> list)) {
            return Set.of();
        }
        Set<String> flags = new LinkedHashSet<>();
        for (Object item : list) {
            if (item instanceof String s && !s.isBlank()) {
                flags.add(s.strip().toUpperCase(Locale.ROOT));
            }
        }
        return flags;
    }

    private static boolean flag(Map<String, Object> input, String key, boolean fallback) {
        return input.get(key) instanceof Boolean b ? b : fallback;
    }

    private static String text(Object value) {
        return value instanceof String s ? s : null;
    }

    private static Double number(Object value) {
        return value instanceof Number n ? n.doubleValue() : null;
    }
}
