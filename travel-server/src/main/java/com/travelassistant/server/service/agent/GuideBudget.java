package com.travelassistant.server.service.agent;

import static com.travelassistant.server.service.agent.PlanningRequest.mode;
import static com.travelassistant.server.service.agent.PlanningRequest.requiresSpecificIntercity;

import com.travelassistant.server.domain.attraction.Attraction;
import com.travelassistant.server.domain.location.RouteMode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/** 统一核算全团费用。已确认金额、参考区间和未报价项分别累计。 */
final class GuideBudget {
    private final PlanningRequest request;
    private final PlanningRequest.Details details;
    private final Integer people;
    private final int count;
    private final List<TravelGuide.Day> days;
    private final List<TravelGuide.Cost> costs;
    private final List<String> notices;

    GuideBudget(
            PlanningRequest request,
            List<TravelGuide.Day> days,
            List<TravelGuide.Cost> costs,
            List<String> notices) {
        this.request = request;
        this.days = days;
        this.costs = costs;
        this.notices = notices;
        details = request.details();
        people =
                request.travelers() != null && request.travelers() > 0 ? request.travelers() : null;
        count = days.size();
    }

    void reconcileCosts() {
        addIntercityCosts();
        adjustTransportCosts();
        applyConfirmedCosts();
    }

    private void addIntercityCosts() {
        String intercityLabel =
                details != null && requiresSpecificIntercity(details)
                        ? details.transportPreference()
                        : mode(details) == RouteMode.DRIVING ? "自驾" : "跨城交通";
        unknown(
                costs,
                "intercity-out",
                "TRANSPORT",
                "去程"
                        + intercityLabel
                        + "："
                        + (details == null || details.origin() == null ? "出发地待补" : details.origin())
                        + " → "
                        + request.destination(),
                people);
        unknown(costs, "intercity-back", "TRANSPORT", "返程" + intercityLabel, people);
    }

    private void adjustTransportCosts() {
        Map<String, TravelGuide.Slot> transportSlots = new HashMap<>();
        for (var day : days) {
            for (var slot : day.slots()) {
                if (slot.kind().equals("TRANSPORT")) {
                    transportSlots.put(slot.id(), slot);
                }
            }
        }
        List<TravelGuide.Cost> remainingTransport = new ArrayList<>();
        for (int i = 0; i < costs.size(); i++) {
            var cost = costs.get(i);
            var slot = transportSlots.get(cost.itemId());
            if (slot == null || slot.route() == null) {
                continue;
            }
            var route = slot.route();
            var fare = route.fare();
            Integer quantity = null;
            BigDecimal price = null;
            String unit = "人";
            String description = slot.title();
            if (slot.title().contains("（打车）")) {
                quantity = details == null ? null : details.vehicles();
                unit = "车次";
                price = fare == null ? null : fare.taxiAlternativePerVehicleCny();
                description += "（地图打车参考，非订单报价；车辆数待确认）";
            } else if (route.mode() == RouteMode.TRANSIT) {
                quantity = people;
                price = fare == null ? null : fare.transitPerPersonCny();
                description += "（地图换乘方案参考总价，非交易报价）";
            } else if (route.mode() == RouteMode.DRIVING) {
                quantity =
                        details == null || details.vehicles() == null || details.vehicles() <= 0
                                ? null
                                : details.vehicles();
                unit = "车次";
                price = fare == null ? null : fare.drivingTollsPerVehicleCny();
                description += "（仅道路收费，车辆数须明确）";
                remainingTransport.add(
                        new TravelGuide.Cost(
                                cost.itemId() + "-operating",
                                "TRANSPORT",
                                slot.title() + "油电等未覆盖费用（不含已列道路收费）",
                                null,
                                quantity,
                                "车次",
                                null,
                                "UNKNOWN",
                                "未取得报价",
                                null));
            } else {
                continue;
            }
            costs.set(
                    i,
                    new TravelGuide.Cost(
                            cost.itemId(),
                            "TRANSPORT",
                            description,
                            price,
                            quantity,
                            unit,
                            price == null || quantity == null
                                    ? null
                                    : price.multiply(BigDecimal.valueOf(quantity)),
                            price == null ? "UNKNOWN" : "REFERENCE",
                            fare == null ? route.source() : fare.source(),
                            (fare == null ? route.queriedAt() : fare.queriedAt()) == null
                                    ? null
                                    : (fare == null ? route.queriedAt() : fare.queriedAt())
                                            .toString()));
        }
        costs.addAll(remainingTransport);
    }

    private void applyConfirmedCosts() {
        if (details != null) {
            Set<String> ids = new HashSet<>();
            for (int i = 0; i < costs.size(); i++) {
                var c = costs.get(i);
                ids.add(c.itemId());
                BigDecimal amount = details.confirmedGroupCosts().get(c.itemId());
                if (amount != null) {
                    String description = c.description();
                    if (c.category().equals("FOOD")) {
                        // 餐馆来自候选检索，用户只确认了餐费。
                        description =
                                switch (c.itemId().substring(c.itemId().indexOf('-') + 1)) {
                                    case "breakfast" -> "早餐";
                                    case "lunch" -> "午餐";
                                    case "dinner" -> "晚餐";
                                    default -> "餐费";
                                };
                    }
                    costs.set(
                            i,
                            new TravelGuide.Cost(
                                    c.itemId(),
                                    c.category(),
                                    description,
                                    amount,
                                    1,
                                    "全团合计",
                                    amount,
                                    "USER_CONFIRMED",
                                    "用户输入，非商家报价",
                                    LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))
                                            .toString()));
                }
            }
            details.confirmedGroupCosts().keySet().stream()
                    .filter(id -> !ids.contains(id))
                    .forEach(id -> notices.add("费用键未匹配本次行程，未计入：" + id));
        }
    }

    record Totals(
            BigDecimal known,
            BigDecimal reference,
            BigDecimal referenceMax,
            BigDecimal perPerson,
            BigDecimal perDay,
            int unknown,
            String verdict) {}

    Totals summarizeBudget() {
        BigDecimal known = BigDecimal.ZERO,
                reference = BigDecimal.ZERO,
                referenceMax = BigDecimal.ZERO;
        int unknown = 0;
        for (var cost : costs) {
            if (cost.groupAmountCny() == null) {
                unknown++;
                continue;
            }
            reference = reference.add(cost.groupAmountCny());
            referenceMax =
                    referenceMax.add(
                            cost.groupAmountMaxCny() == null
                                    ? cost.groupAmountCny()
                                    : cost.groupAmountMaxCny());
            if (cost.priceType().equals("USER_CONFIRMED")) {
                known = known.add(cost.groupAmountCny());
            }
        }
        String verdict = verdict(known, reference, referenceMax, unknown);
        if (details != null
                && details.origin() != null
                && (requiresSpecificIntercity(details) || mode(details) == RouteMode.TRANSIT)) {
            notices.add("跨城交通须确认实际发到站、班次与余票；地图换乘参考不代表已取得指定日期车票。");
        }
        if (mode(details) == RouteMode.DRIVING
                && (details == null || !"TAXI".equals(details.localTransportPreference()))) {
            notices.add("道路收费仅是一部分自驾成本，车辆数未提供时不按人数乘车费，油电/停车等仍需补充。");
        }
        if (mode(details) == RouteMode.CYCLING) {
            notices.add("骑行路线不代表有共享车辆、可停放或适合儿童。");
        }
        if (details != null
                && (details.seniors() != null && details.seniors() > 0
                        || details.children() != null && details.children() > 0)) {
            notices.add("老幼票种尚未核实，门票参考场景不代表已享优惠。");
        }
        notices.add("餐馆候选不代表已选定，营业与实际供餐须核实；参考小计不等于完整预算。");
        notices.add(
                "更换人数、日期、酒店或排除景点后重新生成；用 details.confirmedGroupCosts 按费用键录入全团CNY金额。没有交易报价时不承诺精确账单。");
        return new Totals(
                known,
                reference,
                referenceMax,
                people == null
                        ? null
                        : reference.divide(BigDecimal.valueOf(people), 2, RoundingMode.HALF_UP),
                count == 0
                        ? null
                        : reference.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP),
                unknown,
                verdict);
    }

    static void unknown(
            List<TravelGuide.Cost> costs,
            String id,
            String category,
            String label,
            Integer people) {
        costs.add(
                new TravelGuide.Cost(
                        id,
                        category,
                        label,
                        null,
                        people,
                        people == null ? "全团" : "人",
                        null,
                        "UNKNOWN",
                        "未取得报价",
                        null));
    }

    /** 先检查金额能否比较，再判断已确认费用、参考区间和未知项。 */
    private String verdict(BigDecimal known, BigDecimal reference, BigDecimal upper, int unknown) {
        BigDecimal limit = request.budget();
        if (limit == null) {
            return "NO_BUDGET";
        }
        if (!request.currencyOrDefault().equals("CNY")) {
            return "CURRENCY_MISMATCH";
        }
        if (known.compareTo(limit) > 0) {
            return "EXCEEDS_LIMIT";
        }
        if (reference.compareTo(limit) > 0) {
            return "REFERENCE_EXCEEDS_LIMIT";
        }
        if (upper.compareTo(limit) > 0) {
            return "REFERENCE_RANGE_CROSSES_LIMIT";
        }
        if (unknown > 0 || known.compareTo(reference) != 0) {
            return "CANNOT_DETERMINE";
        }
        return "WITHIN_CONFIRMED_SCOPE";
    }

    /** 仅在来源、有效期和价格文本满足要求时给出票价参考。 */
    static BigDecimal referencePrice(Attraction a, LocalDate date) {
        if (a == null
                || a.ticket() == null
                || a.sourceText() == null
                || List.of("conflict", "expired", "pending")
                        .contains(
                                a.ticketStatus() == null
                                        ? ""
                                        : a.ticketStatus().toLowerCase(Locale.ROOT))) {
            return null;
        }
        String raw = a.ticket().strip();
        if (raw.contains("已过期") || raw.contains("尚未生效")) {
            return null;
        }
        var validity =
                java.util.regex.Pattern.compile(
                                "有效期 (\\d{4}-\\d{1,2}-\\d{1,2}|未返回) 至 (\\d{4}-\\d{1,2}-\\d{1,2}|未返回)")
                        .matcher(raw);
        while (validity.find()) {
            if (date == null) {
                return null;
            }
            try {
                var format = java.time.format.DateTimeFormatter.ofPattern("yyyy-M-d");
                if (!validity.group(1).equals("未返回")
                        && date.isBefore(LocalDate.parse(validity.group(1), format))) {
                    return null;
                }
                if (!validity.group(2).equals("未返回")
                        && date.isAfter(LocalDate.parse(validity.group(2), format))) {
                    return null;
                }
            } catch (java.time.DateTimeException e) {
                return null;
            }
        }
        if (raw.equals("免费") || raw.equals("免票")) {
            return BigDecimal.ZERO;
        }
        var simple =
                java.util.regex.Pattern.compile("(?:成人票[：:]?\\s*)?(\\d+(?:\\.\\d+)?)\\s*(?:元|CNY)?")
                        .matcher(raw);
        if (simple.matches()) {
            return new BigDecimal(simple.group(1));
        }
        if (!raw.contains("成人")) {
            return null;
        }
        var quoted =
                java.util.regex.Pattern.compile("(?:票面价|渠道价)\\s*(\\d+(?:\\.\\d+)?)\\s*元")
                        .matcher(raw);
        return quoted.find() ? new BigDecimal(quoted.group(1)) : null;
    }
}
