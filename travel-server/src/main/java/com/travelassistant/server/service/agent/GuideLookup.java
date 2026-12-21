package com.travelassistant.server.service.agent;

import com.travelassistant.server.domain.attraction.Attraction;
import com.travelassistant.server.domain.food.FoodPlace;
import com.travelassistant.server.domain.location.RouteMode;
import com.travelassistant.server.domain.location.RouteResult;
import com.travelassistant.server.infrastructure.amap.AmapClient;
import com.travelassistant.server.infrastructure.geo.CoordinateTransforms.LatLon;
import java.time.LocalDate;
import java.util.*;

/** 一次规划请求共享的查询缓存、调用额度和失败记录。重排时复用，跨请求隔离。 */
final class GuideLookup {
    private final AmapClient amap;
    private final PlanningRequest request;
    private static final java.util.concurrent.ThreadPoolExecutor QUERY_EXECUTOR =
            new java.util.concurrent.ThreadPoolExecutor(
                    4,
                    4,
                    30,
                    java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<>(16),
                    runnable -> {
                        Thread thread = new Thread(runnable, "guide-query");
                        thread.setDaemon(true);
                        return thread;
                    },
                    new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());

    private static final class QueryDeadline extends RuntimeException {}

    private static String point(LatLon p) {
        return String.format(Locale.ROOT, "%.6f,%.6f", p.lon(), p.lat());
    }

    private record Answer<T>(T value, String failure) {}

    private Answer<List<String>> lodging;
    private Answer<String> parking;
    private int foodCalls, routeCalls, geoCalls, day;
    private final int routeLimit, foodLimit, geoLimit;
    private final long started = System.nanoTime(), durationLimitMillis, deadline;
    private final Set<TravelGuide.QueryIssue> issues = new LinkedHashSet<>();
    private final Map<String, Answer<List<FoodPlace>>> food = new HashMap<>();
    private final Map<String, Answer<RouteResult>> routes = new HashMap<>();
    private final Map<String, Answer<LatLon>> geo = new HashMap<>();

    void beginPass() {
        issues.clear();
        day = 0;
    }

    void beginDay(int dayNumber) {
        day = dayNumber;
    }

    List<TravelGuide.QueryIssue> issues() {
        return List.copyOf(issues);
    }

    /** 同一查询只扣一次额度。重排后仍要在当前使用位置标注查询失败的原因。 */
    private <T> T report(Answer<T> answer, String kind, String target) {
        if (answer.failure() != null) {
            issue(kind, answer.failure(), target);
        }
        return answer.value();
    }

    GuideLookup(
            AmapClient amap,
            PlanningRequest request,
            List<DraftDay> arranged,
            List<Attraction> candidates) {
        this.amap = amap;
        this.request = request;
        Map<String, Attraction> known = new HashMap<>();
        candidates.forEach(a -> known.put(a.id(), a));
        Set<String> endpoints = new HashSet<>(),
                pairs = new HashSet<>(),
                missingNames = new HashSet<>();
        boolean hotel = request.details() != null && request.details().hotel() != null;
        for (DraftDay d : arranged) {
            String previous = null;
            for (var item : d.items()) {
                var coordinate = DraftAssembler.coordinate(known.get(item.attractionId()));
                String endpoint =
                        coordinate == null ? item.name() + "|" + item.city() : point(coordinate);
                endpoints.add(endpoint);
                if (coordinate == null) {
                    missingNames.add(item.name() + "|" + item.city());
                }
                if (previous != null) {
                    pairs.add(previous + "→" + endpoint);
                }
                previous = endpoint;
            }
            if (hotel && !d.items().isEmpty()) {
                pairs.add("hotel→" + d.items().getFirst().attractionId());
                pairs.add(d.items().getLast().attractionId() + "→hotel");
            }
        }
        int days = request.effectiveDays() == null ? 0 : Math.min(30, request.effectiveDays());
        var options = request.details() == null ? null : request.details().queries();
        durationLimitMillis =
                Math.min(
                        60000,
                        Math.max(
                                0,
                                options == null || options.maxDurationMillis() == null
                                        ? Math.min(45000, 15000 + days * 3000)
                                        : options.maxDurationMillis()));
        deadline =
                started + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(durationLimitMillis);
        routeLimit =
                limit(
                        options == null ? null : options.maxRouteCalls(),
                        pairs.size() + 2 + days,
                        64);
        foodLimit =
                limit(options == null ? null : options.maxFoodCalls(), endpoints.size() + 3, 48);
        geoLimit =
                limit(
                        options == null ? null : options.maxGeocodeCalls(),
                        missingNames.size() + 3,
                        32);
    }

    private int limit(Integer requested, int needed, int cap) {
        return Math.min(cap, Math.max(0, requested == null ? needed : requested));
    }

    private void issue(String kind, String reason, String target) {
        issues.add(new TravelGuide.QueryIssue(day, kind, reason, target));
    }

    TravelGuide.QueryUsage usage() {
        return new TravelGuide.QueryUsage(
                routeLimit,
                routeCalls,
                foodLimit,
                foodCalls,
                geoLimit,
                geoCalls,
                durationLimitMillis,
                java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
    }

    private String failureReason(RuntimeException e) {
        return e instanceof QueryDeadline
                ? "DEADLINE_EXCEEDED"
                : e instanceof java.util.concurrent.RejectedExecutionException
                        ? "QUERY_BUSY"
                        : "REQUEST_FAILED";
    }

    private <T> T invoke(java.util.concurrent.Callable<T> call) {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) {
            throw new QueryDeadline();
        }
        var future = QUERY_EXECUTOR.submit(call);
        try {
            return future.get(remaining, java.util.concurrent.TimeUnit.NANOSECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            future.cancel(true);
            throw new QueryDeadline();
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new QueryDeadline();
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("地图查询未完成");
        }
    }

    LatLon coordinate(Attraction a) {
        LatLon point = DraftAssembler.coordinate(a);
        return point != null ? point : a == null ? null : geocode(a.name(), a.city());
    }

    LatLon geocode(String name, String city) {
        String key = name + "|" + city, target = "地点定位：" + name;
        if (geo.containsKey(key)) {
            return report(geo.get(key), "GEOCODE", target);
        }
        if (amap == null || !amap.configured()) {
            issue("GEOCODE", "NOT_CONFIGURED", target);
            return null;
        }
        if (geoCalls >= geoLimit) {
            issue("GEOCODE", "BUDGET_EXHAUSTED", target);
            return null;
        }
        geoCalls++;
        LatLon point = null;
        String reason = "NO_RESULT";
        try {
            String[] parts = invoke(() -> amap.geocode(name, city)).split(",");
            point = new LatLon(Double.parseDouble(parts[1]), Double.parseDouble(parts[0]));
        } catch (RuntimeException e) {
            reason = failureReason(e);
        }
        var answer = new Answer<>(point, point == null ? reason : null);
        geo.put(key, answer);
        return report(answer, "GEOCODE", target);
    }

    List<FoodPlace> food(LatLon center, PlanningRequest.Details details, String target) {
        if (details != null && !details.dietaryRestrictions().isEmpty()) {
            issue("FOOD", "DIETARY_UNVERIFIED", target);
            return List.of();
        }
        if (center == null) {
            issue("FOOD", "NO_COORDINATES", target);
            return List.of();
        }
        String key = point(center);
        String location = target + "（" + key + "）";
        if (food.containsKey(key)) {
            return report(food.get(key), "FOOD", location);
        }
        if (amap == null || !amap.configured()) {
            issue("FOOD", "NOT_CONFIGURED", target);
            return List.of();
        }
        if (foodCalls >= foodLimit) {
            issue("FOOD", "BUDGET_EXHAUSTED", location);
            return List.of();
        }
        foodCalls++;
        List<FoodPlace> result = List.of();
        String reason = "NO_RESULT";
        try {
            result =
                    invoke(() -> amap.searchFoodNearby(key, 2000, 12)).stream()
                            .filter(FoodPlace::usable)
                            .filter(p -> !p.name().matches(".*(星巴克|麦当劳|肯德基|瑞幸|蜜雪冰城).*"))
                            .sorted(
                                    Comparator.comparing(
                                            (FoodPlace p) ->
                                                    p.tags() == null
                                                            || !p.tags()
                                                                    .matches(
                                                                            ".*(小吃|地方|特色|中餐|面).*")))
                            .limit(3)
                            .toList();
        } catch (RuntimeException e) {
            reason = failureReason(e);
        }
        var answer = new Answer<>(result, result.isEmpty() ? reason : null);
        food.put(key, answer);
        return report(answer, "FOOD", location);
    }

    RouteResult crossRoute(
            LatLon from,
            LatLon to,
            String originCity,
            String arrivalCity,
            LocalDate date,
            String target) {
        if (from == null || to == null) {
            issue("ROUTE", "NO_COORDINATES", target);
            return null;
        }
        String key =
                point(from)
                        + ":"
                        + point(to)
                        + ":TRANSIT:"
                        + originCity
                        + ":"
                        + arrivalCity
                        + ":"
                        + date;
        return queryRoute(
                key,
                target,
                () ->
                        amap.route(
                                RouteMode.TRANSIT,
                                point(from),
                                point(to),
                                originCity,
                                arrivalCity,
                                date));
    }

    RouteResult route(
            LatLon from, LatLon to, PlanningRequest.Details details, String city, String target) {
        if (from == null || to == null) {
            issue("ROUTE", "NO_COORDINATES", target);
            return null;
        }
        RouteMode localMode =
                details != null && "TAXI".equals(details.localTransportPreference())
                        ? RouteMode.DRIVING
                        : PlanningRequest.mode(details);
        String key = point(from) + ":" + point(to) + ":" + localMode + ":" + city;
        return queryRoute(key, target, () -> amap.route(localMode, point(from), point(to), city));
    }

    /** 失败也缓存，避免同一段路线反复消耗请求额度。 */
    private RouteResult queryRoute(
            String key, String target, java.util.concurrent.Callable<RouteResult> request) {
        if (routes.containsKey(key)) {
            return report(routes.get(key), "ROUTE", target);
        }
        if (amap == null || !amap.configured()) {
            issue("ROUTE", "NOT_CONFIGURED", target);
            return null;
        }
        if (routeCalls >= routeLimit) {
            issue("ROUTE", "BUDGET_EXHAUSTED", target);
            return null;
        }
        routeCalls++;
        RouteResult route = null;
        String reason = "NO_RESULT";
        try {
            route = invoke(request);
        } catch (RuntimeException error) {
            reason = failureReason(error);
        }
        var answer = new Answer<>(route, route == null ? reason : null);
        routes.put(key, answer);
        return report(answer, "ROUTE", target);
    }

    List<String> lodgingOptions() {
        if (lodging == null) {
            var optionsText = new ArrayList<String>();
            String failure = null;
            if (amap != null && amap.configured()) {
                try {
                    var options =
                            invoke(
                                    () ->
                                            amap.searchPlaces(
                                                    request.destination()
                                                            + " "
                                                            + request.details().lodgingPreference()
                                                            + " 民宿",
                                                    request.destination(),
                                                    3));
                    for (var place : options) {
                        optionsText.add(
                                "住宿检索候选："
                                        + place.name()
                                        + "；地址="
                                        + Objects.toString(place.address(), "未知")
                                        + "；来源=高德地图，查询="
                                        + java.time.Instant.now()
                                        + "；特色匹配仅依据检索，房型、房价与空房未核验");
                    }
                } catch (RuntimeException e) {

                    failure = failureReason(e);
                }
            }
            lodging = new Answer<>(List.copyOf(optionsText), failure);
        }
        return report(lodging, "HOTEL", "住宿候选");
    }

    String parkingNote() {
        if (parking == null) {
            if (amap == null || !amap.configured()) {
                return "";
            }
            var details = request.details();
            String parkingNote = "";
            String reason = null;
            try {
                var parking =
                        invoke(
                                () ->
                                        amap.searchParkingNearby(
                                                details.hotel() == null
                                                        ? request.destination()
                                                        : details.hotel(),
                                                request.destination()));
                if (parking != null) {
                    parkingNote =
                            "；停车候选："
                                    + parking.parkingLots().stream()
                                            .limit(2)
                                            .map(lot -> lot.name() + "（" + lot.address() + "）")
                                            .collect(java.util.stream.Collectors.joining("、"))
                                    + "；价格/空位未知；来源 "
                                    + parking.source()
                                    + "，查询 "
                                    + parking.queriedAt();
                }
            } catch (RuntimeException failure) {

                reason = failureReason(failure);
                parkingNote = "；停车查询未成功，价格与空位未知";
            }
            parking = new Answer<>(parkingNote, reason);
        }
        return report(parking, "PARKING", "停车候选");
    }
}
