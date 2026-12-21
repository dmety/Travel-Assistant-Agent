package com.travelassistant.server.service.agent;

import static com.travelassistant.server.service.agent.GuideBudget.referencePrice;
import static com.travelassistant.server.service.agent.GuideBudget.unknown;
import static com.travelassistant.server.service.agent.PlanningRequest.mode;
import static com.travelassistant.server.service.agent.PlanningRequest.requiresSpecificIntercity;

import com.travelassistant.server.domain.attraction.Attraction;
import com.travelassistant.server.domain.food.FoodPlace;
import com.travelassistant.server.domain.location.RouteMode;
import com.travelassistant.server.domain.location.RouteResult;
import com.travelassistant.server.infrastructure.geo.CoordinateTransforms.LatLon;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** 一轮攻略装配。每次移除无法成行的景点后重新计算路线、餐馆和费用。 */
final class GuideAssembly {
    private final List<Attraction> candidates;
    private final PlanningRequest request;
    private final PlanningRequest.Details details;
    private final GuideLookup lookup;

    private final Map<String, TravelGuide.Slot> alternatives;
    private final List<DraftDay> arranged;
    private final int count;
    private final Integer people;
    private final boolean limited;
    private final LatLon hotel;
    private final List<TravelGuide.Day> days = new ArrayList<>();
    private final List<TravelGuide.Cost> costs = new ArrayList<>();
    private final List<String> notices = new ArrayList<>();
    private final Map<String, Attraction> byId = new HashMap<>();
    private LatLon cityReference = null;
    private RouteResult outbound = null, inbound = null;
    private String parkingNote = "";
    private LatLon originPoint = null;

    GuideAssembly(
            PlanningRequest request,
            List<Attraction> candidates,
            List<DraftDay> original,
            GuideLookup lookup,
            Map<String, TravelGuide.Slot> alternatives) {
        this.candidates = candidates;
        this.request = request;
        this.lookup = lookup;
        this.alternatives = alternatives;
        lookup.beginPass();
        arranged =
                original.stream()
                        .map(
                                day ->
                                        new DraftDay(
                                                day.dayIndex(),
                                                day.date(),
                                                day.note(),
                                                day.items().stream()
                                                        .filter(
                                                                item ->
                                                                        !alternatives.containsKey(
                                                                                "D"
                                                                                        + day
                                                                                                .dayIndex()
                                                                                        + "-visit-"
                                                                                        + item
                                                                                                .attractionId()))
                                                        .toList()))
                        .toList();
        candidates.forEach(a -> byId.put(a.id(), a));
        count = request.effectiveDays() == null ? 0 : Math.min(30, request.effectiveDays());
        people =
                request.travelers() != null && request.travelers() > 0 ? request.travelers() : null;
        details = request.details();
        suggestLodging();
        limited =
                details != null
                                && ((details.seniors() != null && details.seniors() > 0)
                                        || (details.children() != null && details.children() > 0)
                                        || details.mobility() != null)
                        || request.preferences().stream()
                                .anyMatch(p -> p.contains("少走") || p.contains("慢节奏"));
        hotel =
                details == null || details.hotel() == null
                        ? null
                        : lookup.geocode(details.hotel(), request.destination());
    }

    private void suggestLodging() {
        if (details != null && details.hotel() == null && details.lodgingPreference() != null) {
            notices.addAll(lookup.lodgingOptions());
            notices.add(
                    "住宿偏好："
                            + details.lodgingPreference()
                            + "；预计"
                            + Math.max(0, count - 1)
                            + "晚，房间数与每晚报价待确认；选定住宿后需重查每日往返路线");
        }
    }

    private void resolveIntercity() {
        if (details != null
                && details.origin() != null
                && !requiresSpecificIntercity(details)
                && (mode(details) == RouteMode.DRIVING
                        || mode(details) == RouteMode.TRANSIT && details.originCity() != null)) {
            LatLon origin = lookup.geocode(details.origin(), details.originCity());
            originPoint = origin;
            LatLon target = hotel;
            if (target == null && !arranged.isEmpty() && !arranged.getFirst().items().isEmpty()) {
                target =
                        lookup.coordinate(
                                byId.get(arranged.getFirst().items().getFirst().attractionId()));
            }
            if (target == null) {
                cityReference = lookup.geocode(request.destination(), request.destination());
                target = cityReference;
            }
            String arrivalCity =
                    details.arrivalCity() == null ? request.destination() : details.arrivalCity();
            outbound =
                    mode(details) == RouteMode.TRANSIT
                            ? lookup.crossRoute(
                                    origin,
                                    target,
                                    details.originCity(),
                                    arrivalCity,
                                    request.departDate(),
                                    "去程")
                            : lookup.route(origin, target, details, request.destination(), "去程");
            LocalDate backDate =
                    request.returnDate() != null
                            ? request.returnDate()
                            : request.departDate() == null
                                    ? null
                                    : request.departDate().plusDays(Math.max(0, count - 1));
            inbound =
                    mode(details) == RouteMode.TRANSIT
                            ? lookup.crossRoute(
                                    target,
                                    origin,
                                    arrivalCity,
                                    details.originCity(),
                                    backDate,
                                    "返程")
                            : lookup.route(target, origin, details, request.destination(), "返程");
            if (mode(details) == RouteMode.DRIVING) {
                parkingNote = lookup.parkingNote();
            }
        }
        if (details != null && details.origin() != null && originPoint == null) {
            originPoint = lookup.geocode(details.origin(), details.originCity());
        }
    }

    void arrangeDays() {
        resolveIntercity();
        List<Integer> queryOrder = new ArrayList<>();
        if (details != null && details.queries() != null) {
            for (int day : details.queries().priorityDays()) {
                if (day <= count) {
                    queryOrder.add(day);
                }
            }
        }
        for (int day = 1; day <= count; day++) {
            if (!queryOrder.contains(day)) {
                queryOrder.add(day);
            }
        }
        for (int dayNumber : queryOrder) {
            new DayPlan(dayNumber).arrange();
        }
        days.sort(Comparator.comparingInt(TravelGuide.Day::dayIndex));
    }

    TravelGuide finish() {
        GuideBudget budget = new GuideBudget(request, days, costs, notices);
        budget.reconcileCosts();
        addRequirementNotices();
        var totals = budget.summarizeBudget();
        return new TravelGuide(
                List.copyOf(days),
                List.copyOf(costs),
                totals.known(),
                totals.reference(),
                totals.referenceMax(),
                totals.perPerson(),
                totals.perDay(),
                totals.unknown(),
                totals.verdict(),
                List.copyOf(notices),
                lookup.issues(),
                lookup.usage());
    }

    private void addRequirementNotices() {
        if (details != null) {
            for (String must : details.mustVisit()) {
                if (arranged.stream()
                        .flatMap(day -> day.items().stream())
                        .noneMatch(
                                it ->
                                        candidates.stream()
                                                .anyMatch(
                                                        a ->
                                                                a.id().equals(it.attractionId())
                                                                        && AttractionMatching
                                                                                .matchesMustVisit(
                                                                                        must,
                                                                                        a)))) {
                    notices.add("必去点未进入安排：" + must + "；请分别检索并核对位置，不能视为已满足");
                }
            }
        }
        if (details != null && requiresSpecificIntercity(details)) {
            notices.add(
                    "跨城交通要求："
                            + details.transportPreference()
                            + "；尚未取得对应班次、发到时刻和报价，未用普速/公交方案替代，首末日游览待确认");
        }
    }

    private final class DayPlan {
        private final int dayNumber;
        private final DraftDay scheduled;
        private LocalDate date;
        private final List<String> checks = new ArrayList<>();
        private List<TravelGuide.Slot> slots = new ArrayList<>();
        private final String prefix;

        DayPlan(int dayNumber) {
            this.dayNumber = dayNumber;
            lookup.beginDay(dayNumber);

            scheduled =
                    arranged.stream()
                            .filter(day -> day.dayIndex() == dayNumber)
                            .findFirst()
                            .orElse(null);
            date = DraftAssembler.dateForDay(request, dayNumber);
            prefix = "D" + dayNumber;
        }

        void arrange() {
            if (DraftAssembler.avoidsClimbing(request)) {
                checks.add("不爬山要求：已排除资料明确涉及登山的候选；其余候选的坡度、台阶和景区内部步行仍缺证据，不能认定已满足平地/无障碍要求，须确认具体游览路线");
            }
            if (request.returnDate() != null
                    && date != null
                    && date.isAfter(request.returnDate())) {
                checks.add("本日超过返回日期，须先调整日期或天数");
                date = null;
            }
            addOutbound();
            if (details != null && details.restDays().contains(dayNumber)) {
                arrangeRestDay();
                return;
            }
            List<DraftDay.Item> visits = scheduled == null ? List.of() : scheduled.items();
            Attraction firstVisit =
                    visits.isEmpty() ? null : byId.get(visits.getFirst().attractionId());
            LatLon firstCenter = lookup.coordinate(firstVisit);
            if (firstCenter == null && cityReference == null) {
                cityReference = lookup.geocode(request.destination(), request.destination());
            }
            LatLon breakfastCenter = addBreakfast(visits, firstCenter, firstVisit);
            Attraction previous = addVisits(visits);
            addLunch(firstCenter);
            LatLon lastCenter = lookup.coordinate(previous);
            addDinner(previous, breakfastCenter, lastCenter);
            addReturn(previous, lastCenter);
            finishDay();
        }

        private void addOutbound() {
            if (dayNumber == 1 && details != null && details.origin() != null) {
                slots.add(
                        slot(
                                "intercity-out",
                                "出发",
                                "TRANSPORT",
                                details.origin() + " → " + request.destination(),
                                outbound == null
                                        ? "往返衔接待确认"
                                        : mode(details) == RouteMode.TRANSIT
                                                ? "地图跨城换乘参考"
                                                : "地图自驾估算",
                                outbound,
                                outbound == null
                                        ? mode(details) == RouteMode.DRIVING
                                                ? "自驾路线尚未查到，请核对出发/到达点；油电过路费未知，不能确认当日游览衔接"
                                                : "铁路请先确认实际发到站、班次、余票、到达时间，再查到达站→酒店接驳；未编造火车/高铁班次与报价"
                                        : outbound.durationText()
                                                + "，"
                                                + outbound.distanceText()
                                                + (mode(details) == RouteMode.TRANSIT
                                                        ? "；地图换乘参考，班次、发到站、旅行日期与余票须到售票渠道核实"
                                                        : "；地理编码端点须核对，油电等费用未知；长途每2小时休息为规划假设"
                                                                + parkingNote)));
            }
        }

        private void arrangeRestDay() {
            if (dayNumber == 1) {
                slots.add(
                        slot(
                                prefix + "-station-hotel",
                                "到站后",
                                "TRANSPORT",
                                "车站 → 酒店（打车接驳）",
                                "待确认",
                                null,
                                "到达车站、酒店地址、发车时间与打车报价待确认，不编造耗时"));
                unknown(costs, prefix + "-station-hotel", "TRANSPORT", "车站到酒店打车", null);
            }
            slots.add(
                    slot(
                            prefix + "-hotel-rest",
                            "当日",
                            "HOTEL_REST",
                            "酒店休息",
                            "用户指定",
                            null,
                            "只休息，不安排景点；三餐自行安排，费用待确认"));
            if (dayNumber == count) {
                slots.add(
                        slot(
                                prefix + "-hotel-station",
                                "返程前",
                                "TRANSPORT",
                                "酒店 → 车站（打车接驳）",
                                "待确认",
                                null,
                                "返程车站、班次、酒店地址与打车报价待确认，预留候车时间后再定出发时刻"));
                slots.add(
                        slot(
                                "intercity-back",
                                "返程",
                                "TRANSPORT",
                                request.destination()
                                        + " → "
                                        + (details.origin() == null ? "出发地待定" : details.origin()),
                                "班次待确认",
                                inbound,
                                "车次与费用待确认"));
                unknown(costs, prefix + "-hotel-station", "TRANSPORT", "酒店到车站打车", null);
            }
            if (dayNumber < count) {
                unknown(costs, prefix + "-hotel", "HOTEL", "住宿", null);
            }
            unknown(costs, prefix + "-meals", "FOOD", "休息日三餐", people);
            days.add(
                    new TravelGuide.Day(
                            dayNumber,
                            date,
                            List.copyOf(slots),
                            List.of("按用户要求保留车站接驳和酒店休息；端点、班次与费用待确认"),
                            "用户指定休息日"));
        }

        private LatLon addBreakfast(
                List<DraftDay.Item> visits, LatLon firstCenter, Attraction firstVisit) {
            LatLon breakfastCenter =
                    hotel != null ? hotel : firstCenter != null ? firstCenter : cityReference;
            boolean missingDepartureBreakfastAnchor =
                    dayNumber == 1
                            && details != null
                            && details.origin() != null
                            && originPoint == null;
            if (dayNumber == 1
                    && details != null
                    && details.origin() != null
                    && originPoint != null) {
                breakfastCenter = originPoint;
            }
            List<FoodPlace> breakfast =
                    missingDepartureBreakfastAnchor
                            ? List.of()
                            : lookup.food(breakfastCenter, details, "早餐附近餐馆");
            if (missingDepartureBreakfastAnchor) {
                checks.add("已填写出发地但未能定位，首日早餐未推荐目的地餐馆；请在出发地自行安排");
            }
            TravelGuide.Slot outSlot =
                    slots.stream()
                            .filter(it -> it.id().equals("intercity-out"))
                            .findFirst()
                            .orElse(null);
            if (outSlot != null) {
                slots.remove(outSlot);
            }
            meal(slots, prefix + "-breakfast", "早餐", breakfast);

            if (outSlot != null) {
                slots.add(outSlot);
            }
            if (visits.isEmpty()) {
                slots.add(
                        slot(
                                prefix + "-gap",
                                "上午/下午",
                                "GAP",
                                "未覆盖日",
                                "待补充",
                                null,
                                "检索候选不足，保留休息或用户指定活动；不据此建议缩短旅行"));
            }

            if (firstCenter == null && cityReference != null) {
                checks.add("餐馆按城市地理参考点召回，不代表靠近景点、酒店或用户；未算往返餐馆耗时");
            }
            if (firstVisit != null
                    && (hotel != null
                            || details != null
                                    && (details.lodgingPreference() != null
                                            || "TAXI"
                                                    .equals(details.localTransportPreference())))) {
                hotelTransfer(
                        prefix + "-hotel-out",
                        "早餐后",
                        "酒店 → " + firstVisit.name(),
                        hotel,
                        firstCenter);
            }
            return breakfastCenter;
        }

        private void addTransfer(
                Attraction previous, Attraction attraction, String nextName, int visitIndex) {
            LatLon from = lookup.coordinate(previous), to = lookup.coordinate(attraction);
            RouteResult route =
                    lookup.route(
                            from,
                            to,
                            details,
                            attraction.city(),
                            previous.name() + " → " + nextName);
            int walkingLimit =
                    details != null && details.maxWalkingMeters() != null
                            ? Math.max(0, details.maxWalkingMeters())
                            : limited ? 1500 : 5000;
            if (route != null
                    && route.walkingDistanceMeters() != null
                    && route.walkingDistanceMeters() > walkingLimit) {
                checks.add(
                        "景点间步行"
                                + route.walkingDistanceMeters()
                                + "米超过单段上限"
                                + walkingLimit
                                + "米，已撤下步行段，须改乘车或减少景点；景区内部步行量未知");
                route = null;
            }
            slots.add(
                    slot(
                            prefix + "-transfer-" + visitIndex,
                            "景点间",
                            "TRANSPORT",
                            previous.name() + " → " + nextName,
                            route == null ? "待查路线" : "地图估算",
                            route,
                            route == null
                                    ? "缺少可比坐标、配额或可用路线，耗时未知，不能承诺衔接"
                                    : route.durationText()
                                            + "；"
                                            + route.distanceText()
                                            + "；另留30分钟机动（规划假设）；费用未知"));
            unknown(costs, prefix + "-transfer-" + visitIndex, "TRANSPORT", "景点间交通", people);
        }

        private Attraction addVisits(List<DraftDay.Item> visits) {
            Attraction previous = null;
            for (int visitIndex = 0; visitIndex < visits.size(); visitIndex++) {
                var item = visits.get(visitIndex);
                Attraction attraction = byId.get(item.attractionId());
                if (previous != null && attraction != null) {
                    addTransfer(previous, attraction, item.name(), visitIndex);
                }
                String visitId = prefix + "-visit-" + item.attractionId();
                slots.add(
                        slot(
                                visitId,
                                visitIndex == 0 ? "上午" : "下午",
                                "VISIT",
                                item.name(),
                                "待核实可执行性",
                                null,
                                item.note()
                                        + "；票价："
                                        + display(item.ticket())
                                        + "；开放："
                                        + display(item.openTime())
                                        + "；来源："
                                        + item.source()
                                        + "；查询："
                                        + (attraction == null ? "未知" : attraction.retrievedAt())
                                        + "；信息更新："
                                        + (attraction == null
                                                ? "未知"
                                                : attraction.informationUpdatedAt())
                                        + "；暂留"
                                        + (limited ? "半天" : "2~3小时")
                                        + "（游览时长假设）；预约、必玩项目、无障碍设施未核验"));
                BigDecimal price = referencePrice(attraction, date);
                costs.add(
                        new TravelGuide.Cost(
                                visitId,
                                "TICKET",
                                item.name()
                                        + (attraction != null
                                                        && "conflict"
                                                                .equals(attraction.ticketStatus())
                                                ? "门票（来源冲突，未选单一价格）"
                                                : "门票（来源参考，票种/年龄资格待确认）"),
                                price,
                                people,
                                "人",
                                price == null || people == null
                                        ? null
                                        : price.multiply(BigDecimal.valueOf(people)),
                                price == null ? "UNKNOWN" : "REFERENCE",
                                attraction == null
                                        ? item.source()
                                        : attraction.fieldSource("ticket"),
                                ticketDate(attraction)));
                previous = attraction;
            }
            return previous;
        }

        private void addLunch(LatLon firstCenter) {
            LatLon lunchCenter = firstCenter != null ? firstCenter : cityReference;
            List<FoodPlace> food = lookup.food(lunchCenter, details, "午餐附近餐馆");
            if (details != null && !details.dietaryRestrictions().isEmpty()) {
                checks.add("商家未核实忌口、过敏原和交叉接触，餐馆只能待确认，未计参考消费");
            }
            int insert = 0;
            while (insert < slots.size()
                    && !slots.get(insert).kind().equals("VISIT")
                    && !slots.get(insert).kind().equals("GAP")) {
                insert++;
            }
            insert = Math.min(insert + 1, slots.size());
            List<TravelGuide.Slot> midday = new ArrayList<>();
            meal(midday, prefix + "-lunch", "午餐", food);

            midday.add(
                    slot(
                            prefix + "-rest",
                            "午间",
                            "REST",
                            "休息",
                            "规划假设",
                            null,
                            limited ? "预留60~90分钟坐下休息；设施与位置待确认，身体不适则取消下午候选" : "预留60分钟休息及机动，可按实际调整"));
            slots.addAll(insert, midday);
        }

        private void addDinner(Attraction previous, LatLon breakfastCenter, LatLon lastCenter) {
            boolean dinnerAfterHotel =
                    details != null
                            && "TAXI".equals(details.localTransportPreference())
                            && previous != null;
            LatLon dinnerCenter =
                    dinnerAfterHotel ? hotel : lastCenter != null ? lastCenter : breakfastCenter;
            List<FoodPlace> dinnerOptions =
                    dinnerCenter == null ? List.of() : lookup.food(dinnerCenter, details, "晚餐附近餐馆");
            meal(slots, prefix + "-dinner", "晚餐", dinnerOptions);

            if (dinnerAfterHotel) {
                var dinner = slots.removeLast();
                slots.add(
                        new TravelGuide.Slot(
                                dinner.id(),
                                dinner.period(),
                                dinner.kind(),
                                dinner.title(),
                                dinner.status(),
                                dinner.restaurants(),
                                null,
                                dinner.note()
                                        + "；用餐位置=酒店附近"
                                        + (hotel == null
                                                ? "；酒店地址未定，未沿用景区餐馆，餐费未知"
                                                : "；回酒店后用餐，不沿用景区餐馆")));
            }
        }

        private void addReturn(Attraction previous, LatLon lastCenter) {
            if (previous != null
                    && (hotel != null
                            || details != null
                                    && (details.lodgingPreference() != null
                                            || "TAXI"
                                                    .equals(details.localTransportPreference())))) {
                hotelTransfer(
                        prefix + "-hotel-back",
                        "晚餐后",
                        previous.name() + " → 酒店",
                        lastCenter,
                        hotel);
            }
            if (dayNumber == count && details != null && details.origin() != null) {
                slots.add(
                        slot(
                                "intercity-back",
                                "返程",
                                "TRANSPORT",
                                request.destination() + " → " + details.origin(),
                                inbound == null
                                        ? "衔接待确认"
                                        : mode(details) == RouteMode.TRANSIT
                                                ? "地图跨城换乘参考"
                                                : "地图自驾估算",
                                inbound,
                                inbound == null
                                        ? "确认返程发站/班次与出发前接驳，报价和余票未接入"
                                        : inbound.durationText()
                                                + "，"
                                                + inbound.distanceText()
                                                + "；按同一酒店/目的地参考点返程，实际末日出发点改变须重查，交通费用待核实"));
            }
            if (dayNumber < count) {
                unknown(costs, prefix + "-hotel", "HOTEL", "住宿（按旅行日之间一晚，提前入住/延住另补）", null);
            }
            if (limited) {
                checks.add("少步行约束：默认单段1500米（可直接告诉我希望的步行上限）；地图返回的公交步行量可校验，未返回或景区内部步行量仍未知，不承诺无障碍");
            }
            unknown(
                    costs,
                    prefix + "-local",
                    "TRANSPORT",
                    (mode(details) == RouteMode.DRIVING
                                    && (details == null
                                            || !"TAXI".equals(details.localTransportPreference()))
                            ? "其他未列市内交通/停车"
                            : "其他未列市内交通"),
                    people);
            checks.add("时段为假设；未验证开放、预约、游览时长与餐馆营业，不能视为已可执行");
        }

        private void finishDay() {
            var hotelBack =
                    slots.stream()
                            .filter(slot -> slot.id().equals(prefix + "-hotel-back"))
                            .findFirst();
            if (hotelBack.isPresent()
                    && details != null
                    && "TAXI".equals(details.localTransportPreference())) {
                var back = hotelBack.get();
                slots.remove(back);
                int at = slots.size(), lastVisit = -1;
                for (int i = 0; i < slots.size(); i++) {
                    if (slots.get(i).kind().equals("VISIT")) {
                        lastVisit = i;
                    }
                }
                for (int i = lastVisit + 1; i < slots.size(); i++) {
                    if (slots.get(i).kind().equals("REST")
                            || slots.get(i).id().equals(prefix + "-dinner")) {
                        at = i;
                        break;
                    }
                }
                slots.add(at, back);
            }
            slots = new GuideTimeline(slots, byId, checks, date).schedule();
            for (var slot : slots) {
                if (slot.status().equals("UNPLACED") && !alternatives.containsKey(slot.id())) {
                    alternatives.put(slot.id(), slot);
                }
            }
            // 只根据最终时间轴上仍然可用的餐馆计算费用。
            costs.removeIf(c -> c.category().equals("FOOD") && c.itemId().startsWith(prefix + "-"));
            for (var slot : slots) {
                if (slot.kind().equals("MEAL")) {
                    costs.add(mealCost(slot, people));
                }
            }
            for (var alternative : alternatives.values()) {
                if (alternative.id().startsWith(prefix + "-")) {
                    if (slots.stream().noneMatch(it -> it.id().equals(alternative.id()))) {
                        slots.add(alternative);
                    }
                    checks.add(
                            alternative.title()
                                    + "已移到备选，相关路线、餐馆锚点与费用已重新装配"
                                    + (alternative.note().contains("；撤下原因=")
                                            ? "；"
                                                    + alternative
                                                            .note()
                                                            .substring(
                                                                    alternative
                                                                                    .note()
                                                                                    .lastIndexOf(
                                                                                            "；撤下原因=")
                                                                            + 6)
                                            : ""));
                }
            }
            days.add(
                    new TravelGuide.Day(
                            dayNumber,
                            date,
                            List.copyOf(slots),
                            List.copyOf(checks),
                            scheduled == null ? "无可用景点候选；保留空档，不填入未经查询的地点" : scheduled.note()));
        }

        private void hotelTransfer(String id, String period, String title, LatLon from, LatLon to) {
            boolean taxi = details != null && "TAXI".equals(details.localTransportPreference());
            String city = request.destination(); // 缺少酒店坐标时保留接驳需求，耗时和费用待确认。
            RouteResult route = lookup.route(from, to, details, city, title);
            if (taxi) {
                title += "（打车）";
            }
            slots.add(
                    slot(
                            id,
                            period,
                            "TRANSPORT",
                            title,
                            route == null ? "路线待查" : "地图估算",
                            route,
                            route == null
                                    ? (taxi
                                            ? "酒店地址及实际上下车点待确认；打车去程/返程须分别查询，耗时和报价未知"
                                            : "酒店或景点坐标未确定，路线耗时与费用未知")
                                    : route.durationText()
                                            + "，"
                                            + route.distanceText()
                                            + "；另留30分钟机动（假设），费用未知"));
            unknown(costs, id, "TRANSPORT", title, people);
        }
    }

    private static String display(String s) {
        return s == null ? "未知" : s;
    }

    private static TravelGuide.Slot slot(
            String id,
            String period,
            String kind,
            String title,
            String status,
            RouteResult route,
            String note) {
        return new TravelGuide.Slot(id, period, kind, title, status, List.of(), route, note);
    }

    private static void meal(
            List<TravelGuide.Slot> slots, String id, String label, List<FoodPlace> food) {

        slots.add(
                new TravelGuide.Slot(
                        id,
                        label,
                        "MEAL",
                        label,
                        "MEAL_TIME_UNVERIFIED",
                        food,
                        null,
                        "预留60分钟（假设）；附近餐馆为可定位备选，营业原文需按实际餐时核对，不能据名称确认早餐/供餐"));
    }

    private static TravelGuide.Cost mealCost(TravelGuide.Slot slot, Integer people) {
        List<FoodPlace> priced =
                slot.restaurants().stream()
                        .filter(
                                p ->
                                        p.pricePerPersonCny() != null
                                                && Double.isFinite(p.pricePerPersonCny())
                                                && p.pricePerPersonCny() > 0)
                        .sorted(Comparator.comparingDouble(FoodPlace::pricePerPersonCny))
                        .toList();
        FoodPlace first = priced.isEmpty() ? null : priced.getFirst();
        FoodPlace last = priced.isEmpty() ? null : priced.getLast();
        BigDecimal low = first == null ? null : BigDecimal.valueOf(first.pricePerPersonCny());
        BigDecimal high = last == null ? null : BigDecimal.valueOf(last.pricePerPersonCny());
        BigDecimal groupLow =
                low == null || people == null ? null : low.multiply(BigDecimal.valueOf(people));
        BigDecimal groupHigh =
                high == null || people == null ? null : high.multiply(BigDecimal.valueOf(people));
        String description =
                slot.title()
                        + (priced.isEmpty()
                                ? "（未选餐馆，价格未知）"
                                : "候选参考区间（未选餐馆；"
                                        + priced.size()
                                        + "家有价候选"
                                        + (priced.size() == slot.restaurants().size()
                                                ? ""
                                                : "，另有价格未知候选")
                                        + "）");
        return new TravelGuide.Cost(
                slot.id(),
                "FOOD",
                description,
                low,
                people,
                "人",
                groupLow,
                low == null ? "UNKNOWN" : "REFERENCE_RANGE",
                first == null ? "未取得参考价格" : first.source(),
                first == null || first.fetchedAt() == null ? null : first.fetchedAt().toString(),
                groupHigh);
    }

    private static String ticketDate(Attraction a) {
        if (a == null) {
            return null;
        }
        return a.evidenceFor("ticket").stream()
                .filter(e -> java.util.Objects.equals(e.value(), a.ticket()))
                .map(Attraction.FieldEvidence::informationUpdatedAt)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }
}
