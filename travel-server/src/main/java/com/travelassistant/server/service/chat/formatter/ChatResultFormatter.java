package com.travelassistant.server.service.chat.formatter;

import com.travelassistant.server.service.agent.orchestration.AgentEnvelope;
import com.travelassistant.server.service.agent.orchestration.AgentOrchestrator;
import com.travelassistant.server.service.agent.orchestration.DispatchOutcome;
import com.travelassistant.server.service.chat.ChatTools.Card;
import com.travelassistant.server.service.chat.ChatTools.Outcome;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 将工具返回的事实转换为模型摘要和前端卡片，保留核验声明。 */
public final class ChatResultFormatter {
    private ChatResultFormatter() {}

    /** 每轮对话都要重发工具摘要，限制长度以控制上下文占用。 */
    private static final int MAX_SUMMARY = 800;

    private static final int MAX_PLAN_SUMMARY = 1600;

    /** 景点表格里有没有「票价原文」与「票价缺失」：核验声明按实际字段上报，不按工具名猜。 */
    public static List<String> ticketCodes(List<Map<String, Object>> rows) {
        boolean hasPrice = false, missingPrice = false;
        for (Map<String, Object> row : rows) {
            Object ticket = row.get("ticket");
            if (ticket == null || String.valueOf(ticket).isBlank()) {
                missingPrice = true;
            } else {
                hasPrice = true;
            }
        }
        List<String> codes = new ArrayList<>();
        if (missingPrice) {
            codes.add("UNVERIFIED_TICKET");
        }
        if (hasPrice) {
            codes.add("OFFICIAL_NOTICE");
        }
        return codes;
    }

    /**
     * 给模型的草案摘要只保留日期、逐日点位和费用范围；完整攻略由结构化卡片展示， 不把几百行 guideText 再复制进聊天正文或后续模型上下文。
     * 编排层已把空天收敛掉，这里还要明确告诉模型「没排的天不要补」，否则模型会凭常识 把 D3~D10 又填回用户面前。
     */
    public static String planHighlight(
            DispatchOutcome outcome, boolean weatherRequested, int dryWindowDays) {
        for (Map<?, ?> draft : factsOf(outcome, "PLAN_DRAFT")) {
            StringBuilder summary =
                    new StringBuilder(
                            String.valueOf(
                                    draft.get("destination") == null
                                            ? "目的地"
                                            : draft.get("destination")));
            for (DaySummary day : DaySummary.from(draft.get("dailySchedules"))) {
                summary.append("\nD")
                        .append(day.index())
                        .append(day.date())
                        .append(" ")
                        .append(day.places());
            }
            if (weatherRequested && draft.get("weather") instanceof Map<?, ?> weather) {

                summary.append("\n天气预报：")
                        .append(weather.get("city"))
                        .append("，发布时间 ")
                        .append(weather.get("reportTime"))
                        .append("；不是实时天气");
                if (weather.get("days") instanceof List<?> forecasts) {
                    for (Object forecast : forecasts.stream().limit(4).toList()) {
                        if (forecast instanceof Map<?, ?> forecastDay) {
                            summary.append("\n")
                                    .append(forecastDay.get("date"))
                                    .append(" 白天 ")
                                    .append(forecastDay.get("dayWeather"))
                                    .append(" ")
                                    .append(forecastDay.get("dayTemp"))
                                    .append("℃，夜间 ")
                                    .append(forecastDay.get("nightWeather"))
                                    .append(" ")
                                    .append(forecastDay.get("nightTemp"))
                                    .append("℃");
                        }
                    }
                }
                String coverage = scheduledWeatherCoverage(draft, weather);
                if (!coverage.isBlank()) {
                    summary.append("\n旅行日期天气覆盖：").append(coverage);
                }
                if (dryWindowDays > 0) {
                    summary.append("\n连续无降水筛选：")
                            .append(dryWindowEvidence(weather, dryWindowDays, draft.get("days")));
                }
            } else if (weatherRequested) {
                summary.append("\n本次草案未返回天气预报；用户问了天气，需再调用 get_weather 一次；仍未查到时不得判断天气是否适合出行");
                if (dryWindowDays > 0) {
                    summary.append("；连续无雨条件未核验，不能推荐出发日期");
                }
            } else {
                summary.append("\n用户未询问天气，本次不要主动谈天气");
            }
            if (draft.get("candidates") instanceof List<?> candidates) {
                summary.append("；候选共 ").append(candidates.size()).append(" 个");
            }
            if (draft.get("dayScope") instanceof Map<?, ?> scope
                    && scope.get("trimmedDays") instanceof Number trimmed
                    && trimmed.intValue() > 0) {
                summary.append("；另有 ")
                        .append(trimmed.intValue())
                        .append(" 天没有可查景点，草案未硬凑空天，不要替用户补景点或天数");
            }
            if (!draft.containsKey("guide")
                    && draft.get("budgetEstimate") instanceof Map<?, ?> budget
                    && budget.get("message") != null) {
                summary.append("\n门票预算：").append(budget.get("message"));
            }
            if (draft.get("guide") instanceof Map<?, ?> guide) {
                String reference = displayGuideValue(guide.get("referenceSubtotalCny"));
                Object max = guide.get("referenceSubtotalMaxCny");
                if (max instanceof Number
                        && guide.get("referenceSubtotalCny") instanceof Number min
                        && new java.math.BigDecimal(max.toString())
                                        .compareTo(new java.math.BigDecimal(min.toString()))
                                > 0) {
                    reference += "~" + displayGuideValue(max);
                }
                if (guide.get("budgetSummary") != null) {
                    summary.append("\n预算覆盖：").append(guide.get("budgetSummary"));
                }
                summary.append("\n费用：已确认 ")
                        .append(displayGuideValue(guide.get("knownSubtotalCny")))
                        .append(" 元；参考区间 ")
                        .append(reference)
                        .append(" 元；另有 ")
                        .append(displayGuideValue(guide.get("unknownCostCount")))
                        .append(" 项未覆盖。详细费用与来源见攻略卡。");
            }
            return summary.toString();
        }
        return "无";
    }

    public static String dryWindowEvidence(
            Map<?, ?> weather, int requiredDays, Object tripDaysRaw) {
        Object rawDays = weather.get("days");
        TreeMap<LocalDate, Map<?, ?>> byDate = new TreeMap<>();
        if (rawDays instanceof List<?> days) {
            for (Object raw : days) {
                if (!(raw instanceof Map<?, ?> day) || day.get("date") == null) {
                    continue;
                }
                try {
                    byDate.put(LocalDate.parse(String.valueOf(day.get("date"))), day);
                } catch (java.time.DateTimeException ignored) {
                }
            }
        }
        Integer tripDays = tripDaysRaw instanceof Number number ? number.intValue() : null;
        if (byDate.size() < requiredDays) {
            return "本次预报只返回 "
                    + byDate.size()
                    + " 天，少于所需 "
                    + requiredDays
                    + " 天；未能核验连续窗口，不推荐出发日期"
                    + tripCoverageNote(tripDays, byDate.size());
        }
        List<LocalDate> dates = new ArrayList<>(byDate.keySet());
        for (int start = 0; start + requiredDays <= dates.size(); start++) {
            boolean consecutive = true, dry = true;
            for (int offset = 0; offset < requiredDays; offset++) {
                LocalDate date = dates.get(start + offset);
                if (offset > 0 && !date.equals(dates.get(start + offset - 1).plusDays(1))) {
                    consecutive = false;
                }
                Map<?, ?> day = byDate.get(date);
                dry &=
                        forecastTextHasNoPrecipitation(day.get("dayWeather"))
                                && forecastTextHasNoPrecipitation(day.get("nightWeather"));
            }
            if (consecutive && dry) {
                LocalDate from = dates.get(start), to = dates.get(start + requiredDays - 1);
                return ""
                        + from
                        + " 至 "
                        + to
                        + " 的白天/夜间预报文本未出现雨、雪、雷或冰雹关键词；这是当前预报候选，不保证实际天气"
                        + tripCoverageNote(tripDays, byDate.size());
            }
        }
        return "本次覆盖的日期中没有找到符合条件的连续 "
                + requiredDays
                + " 天窗口；未推荐出发日期"
                + tripCoverageNote(tripDays, byDate.size());
    }

    private static boolean forecastTextHasNoPrecipitation(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return false;
        }
        String text = String.valueOf(value);
        return !List.of("雨", "雷", "雪", "冰雹").stream().anyMatch(text::contains);
    }

    private static String tripCoverageNote(Integer tripDays, int forecastDays) {
        return tripDays != null && tripDays > forecastDays
                ? "；行程为 " + tripDays + " 天而天气仅覆盖 " + forecastDays + " 天，剩余天数不能核验"
                : "";
    }

    private static String scheduledWeatherCoverage(Map<?, ?> draft, Map<?, ?> weather) {
        if (!(draft.get("departDate") instanceof String startText)
                || !(draft.get("effectiveDays") instanceof Number dayCount)) {
            return "";
        }
        LocalDate start;
        try {
            start = LocalDate.parse(startText);
        } catch (java.time.DateTimeException e) {
            return "日期格式无效，不能核验";
        }
        java.util.Set<String> covered = new java.util.HashSet<>();
        if (weather.get("days") instanceof List<?> days) {
            for (Object raw : days) {
                if (raw instanceof Map<?, ?> day && day.get("date") != null) {
                    covered.add(String.valueOf(day.get("date")));
                }
            }
        }
        int expected = Math.max(0, Math.min(30, dayCount.intValue())), count = 0;
        List<String> missing = new ArrayList<>();
        for (int i = 0; i < expected; i++) {
            String date = start.plusDays(i).toString();
            if (covered.contains(date)) {
                count++;
            } else {
                missing.add(date);
            }
        }
        return count
                + "/"
                + expected
                + " 天；"
                + (missing.isEmpty()
                        ? "旅行日均有预报，但预报不保证实况"
                        : "缺少 "
                                + String.join("、", missing.stream().limit(5).toList())
                                + (missing.size() > 5 ? " 等日期；不能判断全程天气是否适宜" : "；不能判断全程天气是否适宜"));
    }

    private static String displayGuideValue(Object value) {
        return value == null ? "未知" : String.valueOf(value);
    }

    /** 取第一个声明了目标类别的 CONTENT fact value；没有返回 null。 */
    public static Map<String, Object> firstFactOf(DispatchOutcome outcome, String category) {
        List<Map<?, ?>> facts = factsOf(outcome, category);
        if (facts.isEmpty()) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        facts.getFirst().forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    /** 天气卡片不需要内部类别标记，去掉再发给前端。 */
    public static Map<String, Object> withoutCategory(Map<String, Object> value) {
        Map<String, Object> out = new LinkedHashMap<>(value);
        out.remove("category");
        return out;
    }

    /** Provider 在契约 1.1 上报的结构化核验声明：从这里进入对话链路，不做二次翻译。 */
    public static List<String> providerCodes(DispatchOutcome outcome) {
        return outcome == null || outcome.result() == null
                ? List.of()
                : outcome.result().disclaimers();
    }

    /**
     * 行程与美食都复用 L1 编排：同一个 Provider、同一套契约校验、同一种信封。 这样对话 Agent 拿到的结论与直接调 {@code /api/agent/invoke}
     * 完全一致， 不会出现「对话里说 A、接口说 B」。
     */
    public static Outcome envelopeOutcome(
            AgentOrchestrator orchestrator,
            DispatchOutcome outcome,
            String intent,
            String highlight) {
        return envelopeOutcome(orchestrator, outcome, intent, highlight, false);
    }

    public static Outcome envelopeOutcome(
            AgentOrchestrator orchestrator,
            DispatchOutcome outcome,
            String intent,
            String highlight,
            boolean omitWeatherNotice) {
        Map<String, Object> envelope = AgentEnvelope.view(outcome, orchestrator);
        boolean ok = "OK".equals(outcome.status()) || "DEGRADED".equals(outcome.status());
        String summary =
                ok
                        ? intent
                                + " 结果（provider="
                                + outcome.providerId()
                                + "）："
                                + highlight
                                + summaryTail(outcome, omitWeatherNotice)
                        : intent
                                + " 没有拿到结果："
                                + firstNotice(outcome)
                                + "；尝试结果："
                                + outcome.attempts().stream()
                                        .map(a -> a.providerId() + ":" + a.reason() + a.codes())
                                        .collect(java.util.stream.Collectors.joining("、"));
        int max = "PLAN_DRAFT".equals(intent) ? MAX_PLAN_SUMMARY : MAX_SUMMARY;
        return new Outcome(
                ok,
                cut(summary, max),
                new Card("envelope", intent, envelope),
                providerCodes(outcome));
    }

    public static void appendFact(StringBuilder target, String label, Object value) {
        if (value != null && !String.valueOf(value).isBlank()) {
            target.append("；").append(label).append(" ").append(value);
        } else if ("门票".equals(label)
                || "开放".equals(label)
                || "等级".equals(label)
                || "地址".equals(label)) {
            target.append("；").append(label).append(" 未返回/未核验");
        }
    }

    private static String summaryTail(DispatchOutcome outcome, boolean omitWeatherNotice) {
        List<String> notices = outcome.result() == null ? List.of() : outcome.result().notices();
        List<String> visible =
                notices.stream()
                        .filter(notice -> !omitWeatherNotice || !notice.contains("天气"))
                        .limit(2)
                        .toList();
        return visible.isEmpty() ? "" : "；提示：" + String.join("；", visible);
    }

    public static String firstNotice(DispatchOutcome outcome) {
        List<String> notices = outcome.result() == null ? List.of() : outcome.result().notices();
        return notices.isEmpty() ? "编排层没有给出原因" : notices.get(0);
    }

    private static List<Map<?, ?>> factsOf(DispatchOutcome outcome, String category) {
        List<Map<?, ?>> out = new ArrayList<>();
        if (outcome == null || outcome.result() == null || outcome.result().facts() == null) {
            return out;
        }
        outcome.result()
                .facts()
                .forEach(
                        fact -> {
                            Object value = fact.value();
                            if (value instanceof Map<?, ?> map
                                    && category.equals(String.valueOf(map.get("category")))) {
                                out.add(map);
                            }
                        });
        return out;
    }

    public static String cut(String text) {
        return text.length() > MAX_SUMMARY ? text.substring(0, MAX_SUMMARY) + "…" : text;
    }

    public static String cut(String text, int max) {
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }

    public static String brief(String message) {
        if (message == null) {
            return "无详细信息";
        }
        return message.length() > 120 ? message.substring(0, 120) + "…" : message;
    }

    /** 给模型看的景点逐条文本：评分、票价原文、开放时间都来自数据，缺票价明确写「未核验」。 票价原文可能很长（含适用人群与来源），这里只取第一句避免撑爆上下文；卡片里是全文。 */
    public static String placeLines(List<Map<String, Object>> rows) {
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            StringBuilder line =
                    new StringBuilder("- ").append(String.valueOf(row.getOrDefault("name", "")));
            Object rating = row.get("rating");
            if (rating != null && !String.valueOf(rating).isBlank()) {
                line.append("｜评分 ").append(rating);
            }
            Object comments = row.get("commentCount");
            if (comments != null && !String.valueOf(comments).isBlank()) {
                line.append("（").append(comments).append(" 条评价）");
            }
            String ticket = briefTicket(row.get("ticket"));
            line.append(ticket == null ? "｜门票未核验" : "｜门票 ").append(ticket == null ? "" : ticket);
            Object openTime = row.get("openTime");
            if (openTime != null && !String.valueOf(openTime).isBlank()) {
                line.append("｜开放 ").append(openTime);
            }
            Object level = row.get("level");
            if (level != null && !String.valueOf(level).isBlank()) {
                line.append("｜").append(level);
            }
            Object source = row.get("source");
            if (source != null && !String.valueOf(source).isBlank()) {
                line.append("｜来源 ").append(source);
            }
            Object retrievedAt = row.get("retrievedAt");
            if (retrievedAt != null && !String.valueOf(retrievedAt).isBlank()) {
                line.append("｜查询时间 ").append(retrievedAt);
            }
            if (row.containsKey("informationUpdatedAt")) {
                Object updatedAt = row.get("informationUpdatedAt");
                line.append("｜信息更新时间 ")
                        .append(
                                updatedAt == null || String.valueOf(updatedAt).isBlank()
                                        ? "未返回/未核验"
                                        : updatedAt);
            }
            lines.add(line.toString());
        }
        return String.join("\n", lines);
    }

    private static String briefTicket(Object raw) {
        if (raw == null) {
            return null;
        }
        String text = String.valueOf(raw).strip();
        if (text.isEmpty()) {
            return null;
        }
        String head = text.split("[；;(（]")[0].strip();
        return head.length() > 40 ? head.substring(0, 40) + "…" : head;
    }

    public static String foodHighlight(DispatchOutcome outcome) {
        List<String> rows = new ArrayList<>();
        for (Map<?, ?> fact : factsOf(outcome, "FOOD")) {
            StringBuilder row = new StringBuilder(String.valueOf(fact.get("name")));
            Object tags = fact.get("tags");
            if (tags instanceof List<?> values && !values.isEmpty()) {
                row.append("（标签 ")
                        .append(
                                String.join(
                                        "、",
                                        values.stream().map(String::valueOf).limit(4).toList()))
                        .append('）');
            }
            Object price = fact.get("pricePerPersonCny");
            if (price != null) {
                row.append("；人均 ").append(price).append(" 元");
            }
            appendFact(row, "评分", fact.get("rating"));
            appendFact(row, "直线距离", fact.get("distanceMeters"));
            if (fact.get("distanceMeters") != null) {
                row.append(" 米");
            }
            if ("LOCAL".equals(String.valueOf(fact.get("locality")))) {
                row.append("；本地口味线索");
            }
            appendFact(row, "来源", fact.get("source"));
            appendFact(row, "查询时间", fact.get("queriedAt"));
            rows.add(row.toString());
            if (rows.size() >= 4) {
                break;
            }
        }
        return rows.isEmpty() ? "未找到可用餐馆候选" : String.join("\n", rows);
    }

    /** 只读取卡片中需要展示的字段，兼容旧草案缺失日期或景点的情况。 */
    private record DaySummary(String index, String date, String places) {
        static List<DaySummary> from(Object schedules) {
            List<DaySummary> result = new ArrayList<>();
            if (schedules instanceof List<?> days) {
                for (Object entry : days) {
                    if (entry instanceof Map<?, ?> day) {
                        result.add(
                                new DaySummary(
                                        java.util.Objects.toString(day.get("dayIndex"), "?"),
                                        "（"
                                                + java.util.Objects.toString(
                                                        day.get("date"), "日期未提供")
                                                + "）",
                                        placeNames(day.get("items"))));
                    }
                }
            }
            return result;
        }

        private static String placeNames(Object rawItems) {
            List<String> names = new ArrayList<>();
            if (rawItems instanceof List<?> items) {
                for (Object item : items) {
                    if (item instanceof Map<?, ?> place && place.get("name") != null) {
                        names.add(place.get("name").toString());
                    }
                }
            }
            return names.isEmpty() ? "暂无候选景点" : String.join("、", names);
        }
    }
}
