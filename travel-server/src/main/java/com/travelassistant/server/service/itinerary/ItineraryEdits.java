package com.travelassistant.server.service.itinerary;

import com.travelassistant.server.domain.itinerary.DailyActivity;
import com.travelassistant.server.domain.itinerary.DailySchedule;
import com.travelassistant.server.domain.itinerary.Expense;
import com.travelassistant.server.domain.itinerary.Itinerary;
import com.travelassistant.server.domain.itinerary.Lodging;
import com.travelassistant.server.domain.itinerary.Plan;
import com.travelassistant.server.domain.itinerary.TicketRecord;
import com.travelassistant.server.domain.itinerary.Transport;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

/** 只根据传入的行程快照构造变更，不读取仓库、不持有锁。变更和对应的修改摘要一起返回。 */
final class ItineraryEdits {
    private ItineraryEdits() {}

    record Change(Itinerary updated, String summary) {}

    static Change plan(Itinerary current, Plan plan) {
        ItineraryValidation.validatePlanPeriod(plan);
        return new Change(current.withPlan(plan), describePlanChange(current.plan(), plan));
    }

    static Change daily(Itinerary current, List<DailySchedule> daily) {
        var filled = prepareDaily(current, daily);
        return new Change(
                current.withDaily(filled),
                "更新每日安排：" + filled.size() + " 天 / " + countActivities(filled) + " 项");
    }

    /** 已有日期仍可能含新增活动，日期和活动必须分别分配编号。 */
    static List<DailySchedule> prepareDaily(Itinerary current, List<DailySchedule> daily) {
        List<DailySchedule> filled = new ArrayList<>();
        if (daily == null) {
            return List.of();
        }
        for (int index = 0; index < daily.size(); index++) {
            DailySchedule day = daily.get(index);
            if (day == null) {
                throw missingItem("每日安排", index);
            }
            String dayId = day.id() == null ? UUID.randomUUID().toString() : day.id();
            List<DailyActivity> activities =
                    fillIds(
                            day.activities(),
                            "每日安排中的安排项",
                            DailyActivity::id,
                            (activity, id) ->
                                    new DailyActivity(
                                            id,
                                            activity.time(),
                                            activity.title(),
                                            activity.location(),
                                            activity.note(),
                                            activity.startTime(),
                                            activity.endTime(),
                                            activity.ticketRecord()));
            filled.add(new DailySchedule(dayId, day.date(), day.note(), activities));
        }
        validateTicketReferences(current, filled);
        ItineraryValidation.validateActivityTimes(filled);
        var activityIds = new java.util.HashSet<String>();
        var dayIds = new java.util.HashSet<String>();
        for (DailySchedule day : filled) {
            if (day.id().isBlank() || !dayIds.add(day.id())) {
                throw new InvalidItineraryException("每日安排编号重复或为空");
            }
            for (DailyActivity activity : day.activities()) {
                if (activity.id().isBlank() || !activityIds.add(activity.id())) {
                    throw new InvalidItineraryException("活动编号重复或为空");
                }
            }
        }
        return filled;
    }

    private static void validateTicketReferences(Itinerary current, List<DailySchedule> filled) {
        var previousById = new HashMap<String, DailyActivity>();
        for (var day : current.dailySchedules()) {
            for (var activity : day.activities()) {
                previousById.putIfAbsent(activity.id(), activity);
            }
        }
        for (var day : filled) {
            for (var activity : day.activities()) {
                if (activity.ticketRecord() == null) {
                    continue;
                }
                var previous = previousById.get(activity.id());
                if (previous == null
                        || !Objects.equals(previous.ticketRecord(), activity.ticketRecord())
                        || !Objects.equals(day.date(), activity.ticketRecord().visitDate())) {
                    throw new InvalidItineraryException("购票登记须通过专用接口更新，日期调整前请先处理登记");
                }
            }
        }
    }

    static Change transports(Itinerary current, List<Transport> transports) {
        List<Transport> filled =
                fillIds(
                        transports,
                        "交通",
                        Transport::id,
                        (t, nid) ->
                                new Transport(
                                        nid,
                                        t.mode(),
                                        t.from(),
                                        t.to(),
                                        t.date(),
                                        t.departTime(),
                                        t.arriveTime(),
                                        t.flightNo(),
                                        t.seat(),
                                        t.note()));
        return new Change(current.withTransports(filled), "更新交通：" + filled.size() + " 段");
    }

    static Change lodgings(Itinerary current, List<Lodging> lodgings) {
        List<Lodging> filled =
                fillIds(
                        lodgings,
                        "住宿",
                        Lodging::id,
                        (l, nid) ->
                                new Lodging(
                                        nid,
                                        l.name(),
                                        l.address(),
                                        l.checkIn(),
                                        l.checkOut(),
                                        l.roomType(),
                                        l.note()));
        ItineraryValidation.validateLodgingPeriods(filled);
        return new Change(current.withLodgings(filled), "更新住宿：" + filled.size() + " 处");
    }

    private static Expense withExpenseId(Expense expense, String id) {
        return new Expense(
                id,
                expense.category(),
                expense.amount(),
                expense.currency(),
                expense.date(),
                expense.note(),
                expense.actual(),
                expense.paidBy(),
                expense.sharedWith());
    }

    static Change appendExpense(Itinerary current, Expense expense) {
        var items = new ArrayList<>(current.expenses());
        items.add(withExpenseId(expense, null));
        return expenses(current, items);
    }

    static Change deleteExpense(Itinerary current, String expenseId) {
        var items = new ArrayList<>(current.expenses());
        if (!items.removeIf(expense -> Objects.equals(expense.id(), expenseId))) {
            throw new InvalidItineraryException("费用记录不存在");
        }
        return expenses(current, items);
    }

    static Change expenses(Itinerary current, List<Expense> expenses) {
        var filled = fillIds(expenses, "费用", Expense::id, ItineraryEdits::withExpenseId);
        ItineraryValidation.validateNonNegativeAmounts(filled);
        validateBillSharing(current, filled);
        return new Change(current.withExpenses(filled), "更新费用：" + filled.size() + " 笔");
    }

    private static void validateBillSharing(Itinerary current, List<Expense> filled) {
        var previousById = new HashMap<String, Expense>();
        for (var expense : current.expenses()) {
            previousById.putIfAbsent(expense.id(), expense);
        }
        var participants = new java.util.HashSet<String>();
        participants.add(current.owner());
        current.members().forEach(m -> participants.add(m.username()));

        for (Expense expense : filled) {
            // 历史费用可能涉及已退出的成员，只有分摊关系发生变化才重新核对成员。
            var previous = previousById.get(expense.id());
            if (previous != null
                    && Objects.equals(previous.paidBy(), expense.paidBy())
                    && previous.sharedWith().equals(expense.sharedWith())) {
                continue;
            }
            boolean hasPayer = expense.paidBy() != null && !expense.paidBy().isBlank();
            if (hasPayer != !expense.sharedWith().isEmpty()
                    || (hasPayer
                            && (!participants.contains(expense.paidBy())
                                    || !participants.containsAll(expense.sharedWith())
                                    || new java.util.HashSet<>(expense.sharedWith()).size()
                                            != expense.sharedWith().size()))) {
                throw new InvalidItineraryException("费用付款人和分摊成员须为当前行程成员，且不能重复");
            }
        }
    }

    static Change appendActivity(Itinerary current, LocalDate date, DailyActivity activity) {
        List<DailySchedule> daily = new ArrayList<>(current.dailySchedules());
        int index = -1;
        for (int i = 0; i < daily.size(); i++) {
            if (date.equals(daily.get(i).date())) {
                index = i;
                break;
            }
        }
        if (index >= 0) {
            DailySchedule day = daily.get(index);
            List<DailyActivity> acts = new ArrayList<>(day.activities());
            acts.add(activity);
            daily.set(index, new DailySchedule(day.id(), day.date(), day.note(), acts));
        } else {
            daily.add(new DailySchedule(UUID.randomUUID().toString(), date, "", List.of(activity)));
        }

        return new Change(current.withDaily(daily), "新增安排「" + activity.title() + "」（" + date + "）");
    }

    static Change recordTicket(Itinerary current, String activityId, TicketRecord input) {
        if (input == null
                || input.attractionId() == null
                || input.attractionId().isBlank()
                || input.attractionId().length() > 100
                || input.product() == null
                || input.product().isBlank()
                || input.product().length() > 100
                || input.visitDate() == null
                || input.travelers() == null
                || input.travelers() < 1
                || input.travelers() > 100
                || (input.paidTotal() != null
                        && (input.paidTotal().signum() < 0 || input.paidTotal().scale() > 2))
                || (input.session() != null && input.session().length() > 100)) {
            throw new InvalidItineraryException("请检查景点、产品、日期、人数及非负实付金额（最多两位小数）");
        }
        var record =
                new TicketRecord(
                        input.attractionId(),
                        input.product().strip(),
                        input.visitDate(),
                        input.session(),
                        input.travelers(),
                        input.paidTotal(),
                        java.time.Instant.now(),
                        TicketRecord.SOURCE);
        boolean found = false;
        List<DailySchedule> days = new ArrayList<>();
        for (DailySchedule day : current.dailySchedules()) {
            List<DailyActivity> activities = new ArrayList<>();
            for (DailyActivity a : day.activities()) {
                if (Objects.equals(a.id(), activityId)) {
                    if (!Objects.equals(day.date(), input.visitDate())) {
                        throw new InvalidItineraryException("登记日期与活动日期不一致，请先调整");
                    }
                    found = true;
                    activities.add(
                            new DailyActivity(
                                    a.id(),
                                    a.time(),
                                    a.title(),
                                    a.location(),
                                    a.note(),
                                    a.startTime(),
                                    a.endTime(),
                                    record));
                } else {
                    activities.add(a);
                }
            }
            days.add(new DailySchedule(day.id(), day.date(), day.note(), activities));
        }
        if (!found) {
            throw new InvalidItineraryException("未找到目标活动，请先在行程中创建活动");
        }

        return new Change(current.withDaily(days), "更新用户自报购票登记（未经平台核验）");
    }

    /** 方案变更摘要：只写真正变了的字段，避免每条记录都是同一句废话。 */
    private static String describePlanChange(Plan before, Plan after) {
        if (after == null) {
            return "清空方案";
        }
        Plan b = before == null ? Plan.empty() : before;
        List<String> changed = new ArrayList<>();
        if (!Objects.equals(b.destination(), after.destination())) {
            changed.add("目的地改为「" + ItineraryValidation.describe(after.destination()) + "」");
        }
        if (!Objects.equals(b.summary(), after.summary())) {
            changed.add("概述已更新");
        }
        if (!Objects.equals(b.notes(), after.notes())) {
            changed.add("备注已更新");
        }
        if (!Objects.equals(b.departDate(), after.departDate())
                || !Objects.equals(b.returnDate(), after.returnDate())) {
            changed.add("日期改为 " + dateRangeText(after));
        }
        return changed.isEmpty() ? "更新方案（内容无变化）" : "更新方案：" + String.join("；", changed);
    }

    private static String dateRangeText(Plan plan) {
        if (plan.departDate() == null && plan.returnDate() == null) {
            return "未填写";
        }
        return (plan.departDate() == null ? "未填出发" : plan.departDate().toString())
                + " ~ "
                + (plan.returnDate() == null ? "未填返回" : plan.returnDate().toString());
    }

    private static int countActivities(List<DailySchedule> daily) {
        int total = 0;
        for (DailySchedule d : daily) {
            total += d.activities().size();
        }
        return total;
    }

    private static InvalidItineraryException missingItem(String label, int index) {
        return new InvalidItineraryException(label + "第 " + (index + 1) + " 项为空，请删除该空行后重试");
    }

    private static <T> List<T> fillIds(
            List<T> list,
            String label,
            Function<T, String> idGetter,
            BiFunction<T, String, T> replacer) {
        if (list == null) {
            return List.of();
        }
        List<T> result = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            T item = list.get(i);
            if (item == null) {
                throw missingItem(label, i);
            }
            String id = idGetter.apply(item);
            result.add(id == null ? replacer.apply(item, UUID.randomUUID().toString()) : item);
        }
        return result;
    }
}
