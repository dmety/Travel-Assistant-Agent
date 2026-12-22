package com.travelassistant.server.service.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.infrastructure.ai.DeepSeekClient;
import com.travelassistant.server.service.intent.ConversationState;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** User requirements survive history trimming; provider facts never become user requirements. */
final class TripRequirements {
    private TripRequirements() {}

    static ConversationState update(
            DeepSeekClient model, ObjectMapper mapper, ConversationState old, String text) {
        return update(model, mapper, old, text, List.of());
    }

    static ConversationState update(
            DeepSeekClient model,
            ObjectMapper mapper,
            ConversationState old,
            String text,
            List<com.travelassistant.server.service.intent.ConversationTurn> history) {
        // 意图仅在本轮有效。解析失败时不能重复执行上一轮的确认或修改。
        if (Boolean.TRUE.equals(old.planning().get("_structured"))) {
            Map<String, Object> safe = new LinkedHashMap<>(old.planning());
            safe.put("_intent", "question");
            safe.remove("_uiAction");
            safe.remove("_understandingError");
            old =
                    new ConversationState(
                            old.city(),
                            old.days(),
                            old.travelers(),
                            old.budget(),
                            old.preferences(),
                            safe);
        }
        if (model == null || !model.configured() || text.isBlank()) {
            return withExplicitBudget(old, text);
        }
        try {
            JsonNode patch = extractPatch(model, mapper, old, text, history);
            String intent = patch.path("intent").asText("question");
            if (!Set.of("start", "update", "confirm", "preview", "weather", "question")
                    .contains(intent)) {
                throw new IllegalArgumentException("invalid intent");
            }
            if (!intent.equals("start")) {
                Map<String, Integer> datedVisits = explicitVisitDates(old, text);
                if (!datedVisits.isEmpty()
                        && patch
                                instanceof com.fasterxml.jackson.databind.node.ObjectNode mutable) {
                    if (!text.matches("(?s).*(出发|启程|返程|返回|回程|改期|行程日期|旅行日期|旅行时间).*")) {
                        mutable.remove("departDate");
                        mutable.remove("returnDate");
                    }
                    var detail = mutable.withObject("details");
                    Map<String, Object> assignments = new LinkedHashMap<>();
                    if (old.planning().get("details") instanceof Map<?, ?> prior
                            && prior.get("visitDays") instanceof Map<?, ?> saved) {
                        saved.forEach((k, v) -> assignments.put(k.toString(), v));
                    }
                    assignments.putAll(datedVisits);
                    detail.set("visitDays", mapper.valueToTree(assignments));
                }
            }
            if (text.strip().matches("(?:出方案|生成方案|开始规划|确认开始规划|就这样安排吧)[。！!]?")) {
                intent = "confirm";
            }
            Map<String, Object> planning = mergePlanningState(mapper, old, patch, intent);
            Map<String, Object> details = mergeTripDetails(mapper, old, text, patch, planning);
            return buildConversationState(old, text, patch, intent, planning, details);
        } catch (RuntimeException | java.io.IOException ignored) {
            Map<String, Object> failed = new LinkedHashMap<>(old.planning());
            failed.put("_understandingError", true);
            return withExplicitBudget(
                    new ConversationState(
                            old.city(),
                            old.days(),
                            old.travelers(),
                            old.budget(),
                            old.preferences(),
                            failed),
                    text);
        }
    }

    private static Map<String, Integer> explicitVisitDates(ConversationState state, String text) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (!(state.planning().get("details") instanceof Map<?, ?> details)
                || !(details.get("mustVisit") instanceof List<?> names)) {
            return result;
        }
        try {
            LocalDate departure =
                    LocalDate.parse(String.valueOf(state.planning().get("departDate")));
            for (Object raw : names) {
                String name = raw.toString().replaceAll("(博物院|博物馆|公园|景区)$", "");
                if (name.length() < 2) {
                    continue;
                }
                var match =
                        java.util.regex.Pattern.compile(
                                        java.util.regex.Pattern.quote(name)
                                                + ".{0,12}?(\\d{1,2})月(\\d{1,2})日")
                                .matcher(text);
                boolean found = match.find();
                if (!found) {
                    match =
                            java.util.regex.Pattern.compile(
                                            "(\\d{1,2})月(\\d{1,2})日.{0,5}?"
                                                    + java.util.regex.Pattern.quote(name))
                                    .matcher(text);
                    found = match.find();
                }
                if (found) {
                    LocalDate date =
                            LocalDate.of(
                                    departure.getYear(),
                                    Integer.parseInt(match.group(1)),
                                    Integer.parseInt(match.group(2)));
                    long day = java.time.temporal.ChronoUnit.DAYS.between(departure, date) + 1;
                    if (day >= 1 && day <= 30) {
                        result.put(raw.toString(), (int) day);
                    }
                }
            }
        } catch (java.time.DateTimeException ignored) {
        }
        return result;
    }

    private static ConversationState extractionState(ConversationState state) {
        Map<String, Object> planning = new LinkedHashMap<>(state.planning());
        planning.keySet().removeIf(key -> key.startsWith("_") && !key.equals("_phase"));
        return new ConversationState(
                state.city(),
                state.days(),
                state.travelers(),
                state.budget(),
                state.preferences(),
                planning);
    }

    /** 只取模型明确给出的预算；数字字符串、中文数字也接住，解析不了才回退旧值。 */
    private static BigDecimal budget(JsonNode patch, boolean fresh, BigDecimal old) {
        JsonNode node = patch == null ? null : patch.get("budget");
        BigDecimal parsed = budgetValue(nodeText(node));
        return parsed != null ? parsed : (fresh ? null : old);
    }

    private static String nodeText(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.decimalValue().toPlainString();
        }
        return node.isTextual() ? node.asText() : null;
    }

    /** 把「两千」「二千五」「一万五」「1.5万」「2000元」稳稳解析成一个数；解析不了返回 null。 */
    private static BigDecimal budgetValue(String raw) {
        if (raw == null) {
            return null;
        }
        String s =
                raw.trim()
                        .replaceAll("[¥￥,，\\s]", "")
                        .replace("块钱", "")
                        .replace("块", "")
                        .replace("元", "")
                        .replace("人民币", "")
                        .replace("RMB", "")
                        .replace("rmb", "")
                        .replaceAll("^(预算|全团预算|全团|一共|总共|总|大约|大概|约|差不多)", "")
                        .replaceAll("(大约|大概|约|差不多|左右|上下|前后)$", "")
                        .trim();
        if (s.isEmpty()) {
            return null;
        }
        Matcher mixed = MIXED_AMOUNT.matcher(s);
        if (mixed.matches()) {
            BigDecimal v =
                    new BigDecimal(mixed.group(1))
                            .multiply(BigDecimal.valueOf(unit(mixed.group(2).charAt(0))));
            return v.signum() > 0 ? plain(v) : null;
        }
        if (s.matches("\\d+(?:\\.\\d+)?")) {
            BigDecimal v = new BigDecimal(s);
            return v.signum() > 0 ? plain(v) : null;
        }
        return chineseAmount(s);
    }

    /** 纯中文数字金额；「两三千」这类相邻双数字是模糊区间，不替用户猜一个值。 */
    private static BigDecimal chineseAmount(String s) {
        if (s.matches(".*[一二两三四五六七八九]{2}.*")) {
            return null;
        }
        boolean hasZero = s.indexOf('零') >= 0 || s.indexOf('〇') >= 0;
        long total = 0, section = 0, num = 0, lastUnit = 0;
        for (char c : s.toCharArray()) {
            int d = digit(c);
            if (d >= 0) {
                num = d;
                continue;
            }
            long unit = unit(c);
            if (unit < 0) {
                return null;
            }
            if (unit >= 10000) {
                total += (section + num) * unit;
                section = 0;
                num = 0;
            } else {
                section += (num == 0 ? 1 : num) * unit;
                num = 0;
            }
            lastUnit = unit;
        }
        long value = total + section;
        // 「二千五 / 一万五 / 一千二」口语省略了末位单位：尾数按最近单位的十分位补齐。
        if (num > 0 && !hasZero && lastUnit >= 10 && digit(s.charAt(s.length() - 1)) >= 0) {
            value += num * (lastUnit / 10);
        } else {
            value += num;
        }
        return value > 0 ? BigDecimal.valueOf(value) : null;
    }

    private static int digit(char c) {
        return switch (c) {
            case '零', '〇' -> 0;
            case '一' -> 1;
            case '二', '两' -> 2;
            case '三' -> 3;
            case '四' -> 4;
            case '五' -> 5;
            case '六' -> 6;
            case '七' -> 7;
            case '八' -> 8;
            case '九' -> 9;
            default -> -1;
        };
    }

    private static long unit(char c) {
        return switch (c) {
            case '十' -> 10L;
            case '百' -> 100L;
            case '千' -> 1000L;
            case '万' -> 10000L;
            case '亿' -> 100000000L;
            default -> -1L;
        };
    }

    /** 规整成无科学计数法的 BigDecimal，避免卡片里出现 1.5E+4 这种值。 */
    private static BigDecimal plain(BigDecimal v) {
        return new BigDecimal(v.stripTrailingZeros().toPlainString());
    }

    /** 从用户原话兜底取预算：只认「预算/花费…+金额」或「金额+元/块」。 天数、人数等数字不带这些信号，不会被误当成钱；人均、模糊区间一律不猜。 */
    static BigDecimal budgetFromText(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        if (text.contains("人均") || text.contains("每人")) {
            return null;
        }
        Matcher hint = BUDGET_HINT.matcher(text);
        Matcher money = MONEY_TOKEN.matcher(text);
        String raw = hint.find() ? hint.group(1) : money.find() ? money.group(1) : null;
        return budgetValue(raw);
    }

    private static final String AMOUNT =
            "([0-9][0-9,]*(?:\\.[0-9]+)?(?:[十百千万亿])?|[零〇一二两三四五六七八九十百千万亿]+)";
    private static final Pattern MIXED_AMOUNT = Pattern.compile("^(\\d+(?:\\.\\d+)?)([十百千万亿])$");
    private static final Pattern BUDGET_HINT =
            Pattern.compile(
                    "(?:预算|花费|费用|经费|不超过|控制在|上限|全程|全团|总价|总共)"
                            + "[^0-9零〇一二两三四五六七八九十百千万亿]{0,8}"
                            + AMOUNT
                            + "(?![天日人晚次个])");
    private static final Pattern MONEY_TOKEN = Pattern.compile(AMOUNT + "\\s*(?:元|块钱|块|人民币)");

    private static Integer positive(JsonNode p, String key, Integer fallback) {
        if (p.path(key).canConvertToInt() && p.path(key).asInt() > 0) {
            return p.get(key).asInt();
        }
        return fallback;
    }

    private static Integer partyCount(JsonNode value) {
        if (value.isIntegralNumber() && value.canConvertToInt() && value.intValue() >= 0) {
            return value.intValue();
        }
        if (value.isTextual() && value.asText().strip().matches("\\d+")) {
            try {
                return Integer.valueOf(value.asText().strip());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return value.isBoolean() && !value.asBoolean() ? 0 : null;
    }

    static String summary(ConversationState state) {
        Map<?, ?> details =
                state.planning().get("details") instanceof Map<?, ?> fields ? fields : Map.of();
        List<String> known = new ArrayList<>(),
                missing = new ArrayList<>(),
                optional = new ArrayList<>();
        summarizeEssentials(state, details, known, missing);
        if (state.planning().get("departDate") != null) {
            known.add(state.planning().get("departDate") + "出发");
        } else {
            missing.add("出发日期或大致月份");
        }
        summarizePreferences(state, details, known, missing, optional);
        boolean structured = Boolean.TRUE.equals(state.planning().get("_structured"));
        StringBuilder reply = new StringBuilder(structured ? "【规划条件待确认】" : "【旅行需求收集】");
        if (!known.isEmpty()) {
            reply.append("\n已知：\n- ").append(String.join("\n- ", known)).append("\n");
        }
        if (missing.isEmpty()) {
            reply.append("关键条件已齐，回复‘确认开始规划’即可；也可继续修改。");
        } else {
            reply.append("\n还需确认：\n- ").append(String.join("\n- ", missing)).append("\n");
        }
        if (!optional.isEmpty()) {
            reply.append("\n可选补充：").append(String.join("、", optional)).append("。");
        }
        if (!missing.isEmpty()) {
            reply.append("\n未定项可写‘待定’；也可回复‘先出初稿’查看预览。");
        }
        return reply.toString();
    }

    private static String explicitBudgetScope(String text) {
        String value = text == null ? "" : text.replaceAll("\\s+", "");
        boolean budgetMention =
                value.contains("预算")
                        || value.contains("经费")
                        || value.contains("人均")
                        || value.contains("每人")
                        || value.contains("每位");
        if (!budgetMention) {
            return null;
        }
        if (value.contains("人均") || value.contains("每人") || value.contains("每位")) {
            return "per_person";
        }
        if (value.contains("全团")
                || value.contains("总预算")
                || value.contains("总共")
                || value.contains("合计")
                || value.contains("一共")) {
            return "group_total";
        }
        return null;
    }

    private static String budgetScopeKey(Object scope) {
        if (scope == null) {
            return null;
        }
        String value = scope.toString().toLowerCase(Locale.ROOT);
        if (value.contains("per_person") || value.contains("人均") || value.contains("每人")) {
            return "per_person";
        }
        if (value.contains("group_total") || value.contains("全团") || value.contains("总额")) {
            return "group_total";
        }
        return null;
    }

    static boolean budgetScopeConfirmed(ConversationState state) {
        if (state == null || state.budget() == null) {
            return true;
        }
        Map<?, ?> details =
                state.planning().get("details") instanceof Map<?, ?> map ? map : Map.of();
        return Integer.valueOf(1).equals(state.travelers())
                || budgetScopeKey(details.get("budgetScope")) != null;
    }

    private static String amount(java.math.BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static String transportLabel(Object mode) {
        return switch (mode.toString().toUpperCase(Locale.ROOT)) {
            case "DRIVING" -> "自驾";
            case "TRANSIT" -> "公共交通";
            case "WALKING" -> "步行";
            case "CYCLING" -> "骑行";
            default -> mode.toString();
        };
    }

    private static boolean mentionsWalkingLimit(String preference) {
        return preference.contains("走路")
                || preference.contains("步行")
                || preference.contains("少走")
                || preference.contains("慢节奏")
                || preference.contains("行动不便");
    }

    private static ConversationState withExplicitBudget(ConversationState state, String text) {
        BigDecimal budget = state.budget() == null ? budgetFromText(text) : null;
        return budget == null
                ? state
                : new ConversationState(
                        state.city(),
                        state.days(),
                        state.travelers(),
                        budget,
                        state.preferences(),
                        state.planning());
    }

    private static void summarizeEssentials(
            ConversationState state, Map<?, ?> details, List<String> known, List<String> missing) {
        if (state.city() != null) {
            known.add("目的地" + state.city());
        } else {
            missing.add("目的地");
        }
        if (details.get("origin") != null) {
            known.add(details.get("origin") + "出发");
        } else {
            missing.add("出发地");
        }
        if (state.days() != null) {
            known.add(state.days() + "天");
        } else {
            missing.add("游玩天数");
        }
        if (state.travelers() != null) {
            known.add(
                    state.travelers()
                            + "人"
                            + ("伴侣同行".equals(details.get("companion")) ? "，伴侣同行" : ""));
        } else {
            missing.add("同行人数");
        }
        if (state.budget() != null) {
            String scope = budgetScopeKey(details.get("budgetScope"));
            if ("group_total".equals(scope) || Integer.valueOf(1).equals(state.travelers())) {
                known.add("全团预算" + amount(state.budget()) + "元");
            } else if ("per_person".equals(scope)) {
                String total =
                        state.travelers() == null
                                ? ""
                                : "（"
                                        + state.travelers()
                                        + "人折合全团"
                                        + amount(
                                                state.budget()
                                                        .multiply(
                                                                java.math.BigDecimal.valueOf(
                                                                        state.travelers())))
                                        + "元）";
                known.add("人均预算" + amount(state.budget()) + "元" + total);
            } else {
                known.add("预算" + amount(state.budget()) + "元（口径待确认）");
                missing.add("预算口径（全团总额还是人均）");
            }
        } else {
            missing.add("预算金额及口径");
        }
    }

    private static void summarizePreferences(
            ConversationState state,
            Map<?, ?> details,
            List<String> known,
            List<String> missing,
            List<String> optional) {
        if (details.get("transportMode") != null) {
            known.add("交通" + transportLabel(details.get("transportMode")));
        } else if (details.get("transportPreference") != null) {
            known.add("交通偏好" + details.get("transportPreference"));
        } else {
            missing.add("交通方式（自驾/公共交通/包车或由我安排）");
        }
        if (details.get("seniors") != null) {
            known.add("老人" + details.get("seniors") + "位");
        }
        if (details.get("children") != null) {
            known.add("儿童" + details.get("children") + "位");
        }
        if (details.get("seniors") == null || details.get("children") == null) {
            missing.add("老人和儿童人数（没有可写0）");
        }
        if (details.get("visitDays") != null) {
            known.add("指定游览日" + details.get("visitDays"));
        }
        if (details.get("mobility") != null) {
            known.add("步行要求" + details.get("mobility"));
        } else if (state.preferences().stream().noneMatch(TripRequirements::mentionsWalkingLimit)) {
            optional.add("步行强度或限制（没有可写无）");
        }
        if (details.get("lodgingPreference") != null) {
            known.add("住宿偏好" + details.get("lodgingPreference"));
        }
        if (!state.preferences().isEmpty()) {
            known.add("偏好" + String.join("、", state.preferences()));
        }
        if (details.get("transportPreference") != null) {
            known.add("跨城交通要求" + details.get("transportPreference"));
        }
        if (details.get("maxAttractionsPerDay") instanceof Number limit) {
            known.add("每天最多" + limit + "个景点");
        }
        if (details.get("mustVisit") instanceof List<?> names && !names.isEmpty()) {
            known.add("必去" + names);
        }
        if (details.get("excludedAttractionIds") instanceof List<?> names && !names.isEmpty()) {
            known.add("不去" + names);
        }
        if (state.preferences().isEmpty()
                && !(details.get("mustVisit") instanceof List<?> names && !names.isEmpty())) {
            optional.add("游玩偏好或必去点");
        }
    }

    private static void applyDetailPatch(
            ObjectMapper mapper, String text, JsonNode patch, Map<String, Object> details) {
        if (patch.path("details").isObject()) {
            patch.get("details")
                    .fields()
                    .forEachRemaining(
                            e -> {
                                if (e.getValue().isNull()) {
                                    return;
                                }
                                // 预算口径是财务语义，不能接受模型从人数和金额推断；只从用户原话的显式词语提取。
                                if (e.getKey().equals("budgetScope")) {
                                    return;
                                }
                                if (Set.of("mustVisit", "excludedAttractionIds")
                                        .contains(e.getKey())) {
                                    LinkedHashSet<String> names = new LinkedHashSet<>();
                                    if (details.get(e.getKey()) instanceof List<?> values) {
                                        values.forEach(v -> names.add(v.toString()));
                                    }
                                    e.getValue().forEach(v -> names.add(v.asText()));
                                    details.put(e.getKey(), List.copyOf(names));
                                } else if (Set.of("seniors", "children").contains(e.getKey())) {
                                    if (e.getKey().equals("seniors")
                                            && text.matches("(?s).*(爸妈|父母|爸爸|妈妈).*")
                                            && !text.matches("(?s).*(老人|老年|[0-9一二三四五六七八九十]+岁).*")) {
                                        return;
                                    }
                                    Integer count = partyCount(e.getValue());
                                    if (count != null) {
                                        details.put(e.getKey(), count);
                                    } else if (e.getValue().isBoolean()
                                            && e.getValue().asBoolean()) {
                                        details.remove(e.getKey());
                                    }
                                } else if (e.getKey().equals("confirmedGroupCosts")
                                        && e.getValue().isObject()) {
                                    Map<String, Object> amounts = new LinkedHashMap<>();
                                    if (details.get(e.getKey()) instanceof Map<?, ?> prior) {
                                        prior.forEach((k, v) -> amounts.put(k.toString(), v));
                                    }
                                    e.getValue()
                                            .fields()
                                            .forEachRemaining(
                                                    cost -> {
                                                        if (cost.getValue().isNumber()
                                                                && cost.getValue()
                                                                                .decimalValue()
                                                                                .signum()
                                                                        >= 0) {
                                                            amounts.put(
                                                                    cost.getKey(),
                                                                    cost.getValue().decimalValue());
                                                        }
                                                    });
                                    details.put(e.getKey(), amounts);
                                } else {
                                    details.put(
                                            e.getKey(),
                                            mapper.convertValue(e.getValue(), Object.class));
                                }
                            });
        }
    }

    private static void resolveExplicitPreferences(
            ConversationState old, String text, Map<String, Object> details) {
        if (details.get("visitDays") instanceof Map<?, ?> assignments) {
            LinkedHashSet<String> names = new LinkedHashSet<>();
            if (details.get("mustVisit") instanceof List<?> must) {
                must.forEach(v -> names.add(v.toString()));
            }
            assignments.keySet().forEach(v -> names.add(v.toString()));
            details.put("mustVisit", List.copyOf(names));
        }
        String explicitBudgetScope = explicitBudgetScope(text);
        if (explicitBudgetScope != null) {
            details.put("budgetScope", explicitBudgetScope);
        }
        if (details.get("mustVisit") instanceof List<?> must
                && details.get("excludedAttractionIds") instanceof List<?> excluded) {
            details.put("mustVisit", must.stream().filter(v -> !excluded.contains(v)).toList());
        }
        String hotel = String.valueOf(details.get("hotel"));
        boolean unselected = text.matches("(?s).*(酒店|住宿).{0,4}(未订|没订|未定|没定|未选|没选|还没订).*");
        if (unselected || hotel.matches(".*(附近|周边|一带|片区)$")) {
            if (!hotel.equals("null")) {
                details.putIfAbsent("lodgingPreference", hotel);
            }
            details.remove("hotel");
        }
        if (text.matches("(?s).*(首末日|首尾两天|第一天和最后一天).*") && text.matches("(?s).*(只|仅).*(休息|车站).*")) {
            if (old.days() != null) {
                details.put("restDays", List.of(1, old.days()));
            }
        }
        if (text.contains("只保留") || text.contains("仅保留")) {
            details.put("onlyMustVisit", true);
        }
        if (text.contains("打车")
                || text.contains("出租车")
                || "TAXI".equals(details.get("transportMode"))) {
            details.put("localTransportPreference", "TAXI");
        }
        if (String.valueOf(old.planning().getOrDefault("_lastQuestion", "")).contains("老人和儿童人数")
                && text.strip().matches("(?:总额[，,、\\s]*)?0")) {
            details.put("seniors", 0);
            details.put("children", 0);
        }
    }

    private static Map<String, Object> mergeTripDetails(
            ObjectMapper mapper,
            ConversationState old,
            String text,
            JsonNode patch,
            Map<String, Object> planning) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (planning.get("details") instanceof Map<?, ?> prior) {
            prior.forEach((k, v) -> details.put(k.toString(), v));
        }
        // 行程条件发生变化时，先清空旧总额，再应用本轮明确确认的金额。
        if (patch.has("travelers")
                || patch.has("days")
                || patch.has("departDate")
                || patch.path("details").has("transportMode")) {
            details.remove("confirmedGroupCosts");
        }
        applyDetailPatch(mapper, text, patch, details);
        resolveExplicitPreferences(old, text, details);
        planning.put("details", details);

        return details;
    }

    private static Map<String, Object> mergePlanningState(
            ObjectMapper mapper, ConversationState old, JsonNode patch, String intent) {
        Map<String, Object> planning = new LinkedHashMap<>(old.planning());
        planning.remove("_understandingError");
        planning.remove("_uiAction");
        if (patch.path("uiAction").isObject()) {
            planning.put("_uiAction", mapper.convertValue(patch.get("uiAction"), Map.class));
        }
        if (intent.equals("start")) {
            planning.clear();
        }
        if (!intent.equals("question")) {
            planning.remove("_budgetSummary");
        }
        if (intent.equals("update") && planning.containsKey("_planContext")) {
            planning.put("_phase", "revision_pending");
        }
        planning.put("_structured", true);
        planning.put("_intent", intent);
        if (intent.equals("start")
                || !planning.containsKey("_phase") && !intent.equals("question")) {
            planning.put("_phase", "collecting");
        }
        for (String field : List.of("departDate", "returnDate")) {
            if (patch.hasNonNull(field)) {
                String value = patch.get(field).asText();
                LocalDate.parse(value);
                planning.put(field, value);
            }
        }
        if (patch.has("evidence")) {
            planning.put(
                    "_requirementEvidence", mapper.convertValue(patch.get("evidence"), Map.class));
        }
        if (patch.hasNonNull("weatherRequest")) {
            planning.put("weatherRequest", patch.get("weatherRequest").asText());
        }

        return planning;
    }

    private static JsonNode extractPatch(
            DeepSeekClient model,
            ObjectMapper mapper,
            ConversationState old,
            String text,
            List<com.travelassistant.server.service.intent.ConversationTurn> history)
            throws java.io.IOException {
        String raw =
                model.complete(
                        """
          你只提取旅行需求，不回答用户，不查询事实。输出一个JSON对象，不要Markdown。
          intent只能是 start/update/confirm/preview/weather/question；否定句如不要规划是question。
          已有需求是唯一已保存状态，历史助手正文不能当作已保存字段。结合上轮补问及最近对话理解简短回答，只输出本轮明确修改。
          如上轮问预算口径和老幼人数，用户答“总额，0”，应更新budgetScope=group_total、seniors=0、children=0；有歧义才追问。
          “出方案”“生成方案”“就这样安排吧”是confirm；“不要生成”“先解释”是question。
          “就我一个人，我是年轻人”表示1名年轻成人，无老幼；年龄身份不可写入preferences。
          交通由助手安排时写transportPreference=由助手安排，不伪装成用户选择的公共交通。
          本轮要求天气必须保留weatherRequest、includeWeather，不能因预算未补齐而丢弃。
          只查看地图时intent=question，额外输出uiAction={"type":"MAP_VIEW","day":第几天整数或全程0,"mode":"OVERVIEW或WALKING或DRIVING"}。如“看看第二天怎么走的地图”“查看第二天道路路线”，不修改交通偏好，不重排方案。
          可以输出evidence对象，字段名映射到本轮对应原话；不凭空补充值，不猜日期和景点。
          字段：intent,city(目的地，绝不能把出发地当目的地),days,travelers,budget,preferences(字符串数组),
          departDate/returnDate(YYYY-MM-DD，按天气选日尚未确认时省略),weatherRequest(天气选日原话),
          details对象字段：restDays(只休息不游览的第几天整数数组),onlyMustVisit(明确只保留必去点时true),localTransportPreference(市内打车为TAXI，与跨城高铁分开),origin,originCity,arrivalCity,hotel(仅具体酒店名或地址，特色住宿不填这里),
          lodgingPreference,budgetScope,transportPreference(跨城交通原话，如往返高铁；不得被市内公交地铁覆盖),maxAttractionsPerDay(每天最多景点数，正整数),transportMode(明确自驾DRIVING/公交TRANSIT/步行WALKING/骑行CYCLING),
          seniors不得仅凭爸妈、父母等亲属称谓推断年龄或人数；年龄和老人人数未明确时省略。
          seniors,children(非负整数人数；明确没有=0；只说有但没说数量则省略),mobility,dietaryRestrictions(无忌口为空数组),mustVisit(明确必去的名称数组),
          visitDays(仅用户明确指定的景点名到第几天的对象，如故宫放第二天为{"故宫":2}),excludedAttractionIds(取消/不去的景点名称数组，不编造ID),includeWeather(问天气或按天气选日为true)。
          budgetScope只有用户明确说“全团/总预算”时取group_total，明确说“人均/每人”时取per_person；仅说预算金额时必须省略，不能按人数推断。
          用户明确确认已发生或已报价的费用，提取details.confirmedGroupCosts对象，全团人民币金额。
          键：D1-breakfast/D1-lunch/D1-dinner表示第1天三餐，D1-hotel表示第1晚，intercity-out/intercity-back表示去返程；其他天替换数字。
          预算和期望花费不是确认费用，不能填此对象；人均报价仅在人数明确时乘人数，未知键不猜。
          纠错、指出漏掉景点是update，必须提取被遗漏的必去景点及交通限制，不能作为新旅行清空旧条件。只询问修改方法且暂不生成时是question。
          start仅用于发起新旅行；补充日期人数偏好用update；明确开始规划用confirm；先出初稿用preview。
          问天气用weather；一般问答、读图、否定规划用question。数组仅输出本轮涉及内容。
          """,
                        "今天="
                                + LocalDate.now(ZoneId.of("Asia/Shanghai"))
                                + "\n已有需求="
                                + mapper.writeValueAsString(extractionState(old))
                                + "\n上轮补问="
                                + old.planning().getOrDefault("_lastQuestion", "")
                                + "\n最近对话="
                                + mapper.writeValueAsString(
                                        history == null
                                                ? List.of()
                                                : history.subList(
                                                        Math.max(0, history.size() - 6),
                                                        history.size()))
                                + "\n用户="
                                + text);
        if (raw == null) {
            throw new IllegalArgumentException("empty extraction");
        }
        int begin = raw.indexOf('{'), end = raw.lastIndexOf('}');
        if (begin < 0 || end < begin) {
            throw new IllegalArgumentException("invalid extraction");
        }
        JsonNode patch = mapper.readTree(raw.substring(begin, end + 1));

        return patch;
    }

    private static ConversationState buildConversationState(
            ConversationState old,
            String text,
            JsonNode patch,
            String intent,
            Map<String, Object> planning,
            Map<String, Object> details) {
        boolean fresh = intent.equals("start");
        String city =
                patch.hasNonNull("city") ? patch.get("city").asText() : fresh ? null : old.city();
        Integer days = positive(patch, "days", fresh ? null : old.days());
        Integer people = positive(patch, "travelers", fresh ? null : old.travelers());
        BigDecimal budget = budget(patch, fresh, old.budget());
        List<String> prefs = new ArrayList<>(fresh ? List.of() : old.preferences());
        prefs.removeIf(v -> v.matches(".*(年轻人|老年人|成年人|[0-9]+岁).*"));
        if (patch.path("preferences").isArray()) {
            patch.get("preferences")
                    .forEach(
                            v -> {
                                if (!v.asText().matches(".*(年轻人|老年人|成年人|[0-9]+岁).*")
                                        && !prefs.contains(v.asText())) {
                                    prefs.add(v.asText());
                                }
                            });
        }
        if (Integer.valueOf(2).equals(people)
                && text.matches("(?s).*(和|跟|带)(我|我的)?(女朋友|男朋友|女友|男友|对象|伴侣).*")) {
            details.put("companion", "伴侣同行");
        } else if (!Integer.valueOf(2).equals(people)
                || text.matches("(?s).*(改成|换成|改为).*(朋友|家人|同事|同学).*")) {
            details.remove("companion");
        }
        if (people != null && people == 1 && !details.containsKey("budgetScope")) {
            details.put("budgetScope", "group_total");
        }
        if (people != null && people == 1 && text.matches("(?s).*(年轻人|年轻成人|我自己.{0,4}年轻).*")) {
            details.put("seniors", 0);
            details.put("children", 0);
        }
        if (text.matches("(?s).*(交通|怎么去).*(你.{0,3}安排|由你安排|你决定).*")) {
            details.put("transportPreference", "由助手安排");
            if (!text.matches("(?s).*(公交|地铁|公共交通|自驾|打车).*")) {
                details.remove("transportMode");
            }
        }
        if (text.contains("总额")) {
            details.put("budgetScope", "group_total");
        }
        return withExplicitBudget(
                new ConversationState(city, days, people, budget, prefs, planning), text);
    }
}
