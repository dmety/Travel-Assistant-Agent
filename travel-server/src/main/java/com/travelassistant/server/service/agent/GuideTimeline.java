package com.travelassistant.server.service.agent;

import com.travelassistant.server.domain.attraction.Attraction;
import com.travelassistant.server.domain.food.FoodPlace;
import com.travelassistant.server.domain.location.RouteMode;
import java.time.LocalDate;
import java.util.*;

/** 一天的时间轴。缺少交通耗时时只保留顺序，避免将假设时间当成可执行安排。 */
final class GuideTimeline {
    private final List<TravelGuide.Slot> slots;
    private final Map<String, Attraction> byId;
    private final List<String> checks;
    private final LocalDate date;
    private int cursor = 8 * 60;
    private boolean anchored;
    private final List<TravelGuide.Slot> result = new ArrayList<>();
    private final Set<String> movedMeals = new HashSet<>();

    GuideTimeline(
            List<TravelGuide.Slot> slots,
            Map<String, Attraction> byId,
            List<String> checks,
            LocalDate date) {
        this.slots = slots;
        this.byId = byId;
        this.checks = checks;
        this.date = date;
        anchored =
                slots.stream()
                        .noneMatch(
                                slot ->
                                        slot.id().startsWith("intercity-")
                                                && (slot.route() == null
                                                        || slot.route().mode()
                                                                == RouteMode.TRANSIT));
    }

    List<TravelGuide.Slot> schedule() {
        if (!anchored) {
            checks.add("跨城到达或返程班次未确认，当日景点仅为待确认候选，不能承诺可执行");
        }
        for (var slot : slots) {
            scheduleSlot(slot);
        }
        if (anchored && cursor > 1260) {
            checks.add("本日假设安排晚于21点，建议删减/换日，不视为已可执行");
        }
        return result;
    }

    private void scheduleSlot(TravelGuide.Slot slot) {
        if (movedMeals.contains(slot.id())) {
            return;
        }
        if (unverifiedTransport(slot)) {
            return;
        }
        int duration =
                switch (slot.kind()) {
                    case "VISIT" -> slot.note().contains("半天") ? 240 : 150;
                    case "MEAL" -> 60;
                    case "REST" -> 90;
                    case "TRANSPORT" -> (slot.route().durationSeconds() + 59) / 60 + 30;
                    default -> 180;
                };
        if (slot.kind().equals("MEAL") && slot.title().equals("午餐")) {
            cursor = Math.max(cursor, 720);
        }
        if (slot.kind().equals("MEAL") && slot.title().equals("晚餐")) {
            cursor = Math.max(cursor, 1080);
        }
        if (unverifiedMeal(slot, duration)) {
            return;
        }
        if (slot.kind().equals("REST") && (cursor >= 15 * 60 || !anchored)) {
            return;
        }
        if (conflictsWithReturn(slot, duration)) {
            return;
        }
        String status = slot.status();
        if (slot.kind().equals("VISIT")) {
            status = admitVisit(slot, duration);
            if (status == null) {
                return;
            }
        }
        if (slot.kind().equals("MEAL")) {
            result.add(
                    checkedMeal(
                            guardAdmission(slot, byId, cursor, duration, anchored, date, checks),
                            cursor,
                            duration,
                            anchored,
                            date));
            if (anchored) {
                cursor += duration;
            }
            return;
        }
        result.add(
                new TravelGuide.Slot(
                        slot.id(),
                        anchored
                                ? clock(cursor) + "~" + clock(cursor + duration) + "（假设）"
                                : "示意顺序（到达时间待定）",
                        slot.kind(),
                        slot.title(),
                        status,
                        slot.restaurants(),
                        slot.route(),
                        slot.note()));
        if (anchored) {
            cursor += duration;
        }
    }

    private boolean unverifiedTransport(TravelGuide.Slot slot) {
        if (slot.kind().equals("TRANSPORT")
                && slot.id().startsWith("intercity-")
                && slot.route() != null
                && slot.route().mode() == RouteMode.TRANSIT) {
            result.add(
                    new TravelGuide.Slot(
                            slot.id(),
                            "班次及发到时刻待确认",
                            "TRANSPORT",
                            slot.title(),
                            "CONNECTION_UNVERIFIED",
                            slot.restaurants(),
                            slot.route(),
                            slot.note()));
            anchored = false;
            checks.add(slot.title() + "只有地图换乘参考，尚无已确认班次，未用假设出发时刻推算当日景点到达时间");
            return true;
        }
        if (slot.kind().equals("TRANSPORT")
                && (slot.route() == null || slot.route().durationSeconds() <= 0)) {
            result.add(
                    new TravelGuide.Slot(
                            slot.id(),
                            "衔接未验证，耗时未知",
                            "TRANSPORT",
                            slot.title(),
                            "CONNECTION_UNVERIFIED",
                            slot.restaurants(),
                            null,
                            slot.note()));
            anchored = false;
            checks.add(slot.title() + "未返回有效耗时；后续仅展示顺序，不确认到达、营业或可游览性");
            return true;
        }
        return false;
    }

    private boolean unverifiedMeal(TravelGuide.Slot slot, int duration) {
        if (slot.kind().equals("MEAL")) {
            int preferred =
                    slot.title().equals("午餐") ? 720 : slot.title().equals("晚餐") ? 1080 : 480;
            int latest = preferred + 120;
            if (!anchored) {
                result.add(
                        checkedMeal(
                                guardAdmission(
                                        slot, byId, preferred, duration, false, date, checks),
                                preferred,
                                duration,
                                false,
                                date));
                return true;
            }
            if (cursor > latest) {
                result.add(
                        new TravelGuide.Slot(
                                slot.id(),
                                clock(preferred) + "~" + clock(preferred + 60) + "（建议餐时，地点待确认）",
                                "MEAL",
                                slot.title(),
                                "MEAL_TIME_UNVERIFIED",
                                List.of(),
                                null,
                                "用餐时间与交通/游览衔接未核验，长途期间可自备餐；不将不匹配地点计入餐费"));
                checks.add(slot.title() + "与行程衔接未确认，保留正常餐时，供餐地点与费用待补");
                return true;
            }
        }
        return false;
    }

    private boolean conflictsWithReturn(TravelGuide.Slot slot, int duration) {
        if (slot.kind().equals("VISIT") && anchored) {
            int latest = 18 * 60;
            var back =
                    slots.stream()
                            .filter(it -> it.id().equals("intercity-back") && it.route() != null)
                            .findFirst();
            if (back.isPresent() && back.get().route().mode() != RouteMode.TRANSIT) {
                latest =
                        Math.min(
                                latest,
                                21 * 60 - (back.get().route().durationSeconds() + 59) / 60 - 60);
            }
            if (cursor + duration > latest) {
                result.add(
                        new TravelGuide.Slot(
                                slot.id(),
                                "备选，未排入",
                                "ALTERNATIVE",
                                slot.title(),
                                "UNPLACED",
                                List.of(),
                                null,
                                slot.note() + "；撤下原因=交通或返程压缩当日游览时间，不能挤占正常用餐与休息"));
                checks.add(slot.title() + "与到达/返程时间冲突，已移至备选");
                return true;
            }
        }
        return false;
    }

    /** 无法连续游览时，已将该景点移到备选，返回空状态。 */
    private String admitVisit(TravelGuide.Slot slot, int duration) {
        String status = slot.status();
        String note = slot.note();
        Attraction a =
                byId.values().stream()
                        .filter(it -> slot.id().endsWith("-visit-" + it.id()))
                        .findFirst()
                        .orElse(null);
        String opening = a == null ? null : a.openTime();
        OpeningHours.Result hours = OpeningHours.evaluate(opening, date);
        if (a != null
                && !"conflict".equals(a.openTimeStatus())
                && hours.status() == OpeningHours.Status.CLOSED) {
            result.add(
                    new TravelGuide.Slot(
                            slot.id(),
                            "备选，未排入",
                            "ALTERNATIVE",
                            slot.title(),
                            "UNPLACED",
                            List.of(),
                            null,
                            note + "；撤下原因=原文明示游览日不开放：" + opening));
            checks.add(slot.title() + "原文明示游览日不开放：" + opening);
            return null;
        }
        if (anchored
                && a != null
                && !"conflict".equals(a.openTimeStatus())
                && hours.status() == OpeningHours.Status.OPEN) {
            var fit = hours.findStart(cursor, duration);
            if (fit.isEmpty()) {
                result.add(
                        new TravelGuide.Slot(
                                slot.id(),
                                "备选，未排入",
                                "ALTERNATIVE",
                                slot.title(),
                                "UNPLACED",
                                List.of(),
                                null,
                                note + "；撤下原因=当天开放时段无法连续游览：" + opening));
                checks.add(slot.title() + "在当天各开放时段内均无法连续完成，已撤下；不能把中午闭园算作游览或假定可重复入园");
                return null;
            }
            if (fit.getAsInt() > cursor) {
                int lunchStart = Math.max(cursor, 720);
                if (lunchStart + 60 <= fit.getAsInt()) {
                    var lunch =
                            slots.stream()
                                    .filter(
                                            it ->
                                                    it.kind().equals("MEAL")
                                                            && it.title().equals("午餐")
                                                            && !movedMeals.contains(it.id())
                                                            && result.stream()
                                                                    .noneMatch(
                                                                            done ->
                                                                                    done.id()
                                                                                            .equals(
                                                                                                    it
                                                                                                            .id())))
                                    .findFirst();
                    if (lunch.isPresent()) {
                        result.add(checkedMeal(lunch.get(), lunchStart, 60, true, date));
                        movedMeals.add(lunch.get().id());
                        checks.add("等待下一开放时段期间先安排午餐，闭园/等待时间未计入景点游览");
                    }
                }
                checks.add(slot.title() + "须等待到 " + clock(fit.getAsInt()) + " 的下一开放时段，等待未计作游览");
            }
            cursor = fit.getAsInt();
        } else {
            status = "TIME_UNVERIFIED";
            checks.add(slot.title() + "开放原文未能解析、存在冲突或到达时间未确定，时间安排尚未验证：" + hours.reason());
        }
        return status;
    }

    private static TravelGuide.Slot guardAdmission(
            TravelGuide.Slot slot,
            Map<String, Attraction> places,
            int cursor,
            int duration,
            boolean anchored,
            LocalDate date,
            List<String> checks) {
        List<FoodPlace> kept = new ArrayList<>();
        for (FoodPlace food : slot.restaurants()) {
            String address = food.address() == null ? "" : food.address();
            // 仅采用明确的包含关系，不能根据坐标相近推断餐馆位于景区内。
            Attraction parent =
                    places.values().stream()
                            .filter(
                                    a ->
                                            a.name() != null
                                                    && address.contains(a.name())
                                                    && (address.contains("内")
                                                            || address.contains("院")))
                            .findFirst()
                            .orElse(null);
            boolean internal =
                    parent != null
                            || address.contains("园内")
                            || address.contains("院内")
                            || address.contains("宫内")
                            || address.matches(".*(?:宫|殿|院)$");
            if (internal
                    && (parent == null
                            || !anchored
                            || !Boolean.TRUE.equals(
                                    OpeningHours.covers(
                                            parent.openTime(), date, cursor, duration)))) {
                checks.add(
                        slot.title() + "：" + food.name() + "存在景区内部位置线索，入园条件与用餐时段未能同时满足，未作为本餐候选或计费");
            } else {
                kept.add(food);
            }
        }
        return new TravelGuide.Slot(
                slot.id(),
                slot.period(),
                slot.kind(),
                slot.title(),
                slot.status(),
                List.copyOf(kept),
                slot.route(),
                slot.note());
    }

    private static TravelGuide.Slot checkedMeal(
            TravelGuide.Slot slot, int cursor, int duration, boolean anchored, LocalDate date) {
        List<FoodPlace> kept = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        List<String> closed = new ArrayList<>();
        for (FoodPlace food : slot.restaurants()) {
            Boolean coverage = OpeningHours.covers(food.openHours(), date, cursor, duration);
            if (Boolean.FALSE.equals(coverage)) {
                closed.add(
                        food.name()
                                + "（"
                                + food.address()
                                + "，GCJ-02 "
                                + food.lon()
                                + ","
                                + food.lat()
                                + "）");
            } else {
                kept.add(food);
                if (coverage == null) {
                    unknown.add(food.name());
                }
            }
        }
        String status =
                kept.isEmpty()
                        ? "NO_MEAL_MATCH"
                        : !unknown.isEmpty() || !anchored
                                ? "MEAL_TIME_UNVERIFIED"
                                : "HOURS_COVER_PLAN";
        String note =
                slot.note()
                        + "; 校验用餐时间="
                        + (anchored
                                ? clock(cursor) + "~" + clock(cursor + duration)
                                : clock(cursor)
                                        + "~"
                                        + clock(cursor + duration)
                                        + "（仅建议餐时，到达尚未确认）");
        if (!unknown.isEmpty()) {
            note += "；营业/供餐未核验的可定位备选：" + String.join("、", unknown);
        }
        if (!closed.isEmpty()) {
            note += "；营业原文不覆盖实际餐时，未作为本餐候选/费用：" + String.join("、", closed);
        }
        return new TravelGuide.Slot(
                slot.id(),
                anchored ? clock(cursor) + "~" + clock(cursor + duration) + "（假设）" : "示意顺序（到达时间待定）",
                "MEAL",
                slot.title(),
                status,
                List.copyOf(kept),
                null,
                note);
    }

    private static String clock(int minutes) {
        return (minutes >= 1440 ? "次日" : "")
                + String.format(Locale.ROOT, "%02d:%02d", minutes / 60 % 24, minutes % 60);
    }
}
