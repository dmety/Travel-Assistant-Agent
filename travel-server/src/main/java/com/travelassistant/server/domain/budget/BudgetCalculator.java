package com.travelassistant.server.domain.budget;

import com.travelassistant.server.domain.itinerary.DailyActivity;
import com.travelassistant.server.domain.itinerary.DailySchedule;
import com.travelassistant.server.domain.itinerary.Expense;
import com.travelassistant.server.domain.itinerary.Itinerary;
import com.travelassistant.server.domain.itinerary.Lodging;
import com.travelassistant.server.domain.itinerary.Plan;
import com.travelassistant.server.domain.itinerary.Transport;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 预算汇总与行程体检的纯计算规则（不含 IO 与 Spring，便于单独验证）。
 *
 * <p>两个刻意的取舍：
 *
 * <ul>
 *   <li><b>不跨币种相加</b>：100 元 + 100 美元 = 200 是错的。不同币种分别成行，并给出说明， 汇率换算需要外部数据源与时间点，属于 V2 之后的能力。
 *   <li><b>不静默丢弃脏数据</b>：金额为空的条目进「待填写」，为负的条目照实计入合计 并在说明里点出——写入时已拦截，能出现的只可能是历史数据。
 * </ul>
 */
public final class BudgetCalculator {

    /** 未指定币种时使用的默认币种。 */
    public static final String DEFAULT_CURRENCY = "CNY";

    /** 未填写类别时使用的占位类别。 */
    public static final String UNCATEGORIZED = "未分类";

    private BudgetCalculator() {}

    /** 汇总预算：各币种合计、各分类合计、待填写条目与口径说明。 */
    public static BudgetSummary summarize(Itinerary itinerary) {
        Map<String, BigDecimal> amountByCurrency = new TreeMap<>();
        Map<String, Integer> countByCurrency = new TreeMap<>();
        Map<String, BigDecimal> amountByCategory = new LinkedHashMap<>();
        Map<String, Integer> countByCategory = new LinkedHashMap<>();
        List<PendingExpense> pending = new ArrayList<>();
        int negative = 0;

        for (Expense e : expensesOf(itinerary)) {
            String currency = currencyOf(e);
            String category = categoryOf(e);
            BigDecimal amount = e.amount();
            if (amount == null) {
                pending.add(new PendingExpense(e.id(), category, e.note()));
                continue;
            }
            if (amount.signum() < 0) {
                negative++;
            }
            amountByCurrency.merge(currency, amount, BigDecimal::add);
            countByCurrency.merge(currency, 1, Integer::sum);
            String key = categoryKey(currency, category);
            amountByCategory.merge(key, amount, BigDecimal::add);
            countByCategory.merge(key, 1, Integer::sum);
        }

        String primary = pickPrimaryCurrency(countByCurrency);
        List<CurrencyTotal> totals = new ArrayList<>();
        totals.add(
                new CurrencyTotal(
                        primary,
                        scale(amountByCurrency.get(primary)),
                        countByCurrency.getOrDefault(primary, 0)));
        for (String currency : amountByCurrency.keySet()) {
            if (!currency.equals(primary)) {
                totals.add(
                        new CurrencyTotal(
                                currency,
                                scale(amountByCurrency.get(currency)),
                                countByCurrency.getOrDefault(currency, 0)));
            }
        }

        List<CategoryTotal> byCategory = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> entry : amountByCategory.entrySet()) {
            String[] parts = entry.getKey().split("\u0000", 2);
            byCategory.add(
                    new CategoryTotal(
                            parts[1],
                            parts[0],
                            scale(entry.getValue()),
                            countByCategory.getOrDefault(entry.getKey(), 0)));
        }
        byCategory.sort(
                Comparator.comparing(CategoryTotal::currency)
                        .thenComparing(CategoryTotal::category));

        List<String> currencies = new ArrayList<>(new TreeSet<>(amountByCurrency.keySet()));
        boolean mixed = currencies.size() > 1;
        int itemCount = countByCurrency.values().stream().mapToInt(Integer::intValue).sum();

        List<String> notes = new ArrayList<>();
        if (mixed) {
            notes.add(
                    "存在 "
                            + currencies.size()
                            + " 种币种（"
                            + String.join("、", currencies)
                            + "），本汇总未做汇率换算，请按币种分别核对，不要把不同币种的金额直接相加");
        }
        if (negative > 0) {
            notes.add("有 " + negative + " 笔费用金额为负数，写入时应被拒绝，疑为历史数据，已照实计入合计");
        }
        if (!pending.isEmpty()) {
            notes.add("有 " + pending.size() + " 笔费用未填写金额，已标记为待填写，未计入合计");
        }

        return new BudgetSummary(
                primary,
                List.copyOf(totals),
                List.copyOf(byCategory),
                itemCount,
                pending.size(),
                List.copyOf(pending),
                List.copyOf(currencies),
                mixed,
                List.copyOf(notes));
    }

    /**
     * 预算分析（V3 第 2 节）：上限、预计、实际、差额、人均与超支提示。
     *
     * <p>口径统一在「费用主币种」下计算。上限币种与之不一致时**不换算、也不硬减**， 直接标 {@code comparable=false}：5000 元上限减 800
     * 美元支出得出的差额是错的， 与其给一个看起来精确的错误数字，不如说清楚为什么算不了。
     *
     * @param travelersOverride 调用方指定的人数；{@code null} 或非正数时按「创建者 + 成员」计算
     */
    public static BudgetAnalysis analyze(Itinerary itinerary, Integer travelersOverride) {
        Plan plan = itinerary.plan();
        BigDecimal limit = plan == null ? null : plan.budgetLimit();
        String limitCurrency =
                (plan == null || plan.budgetCurrency() == null || plan.budgetCurrency().isBlank())
                        ? DEFAULT_CURRENCY
                        : plan.budgetCurrency().strip().toUpperCase(Locale.ROOT);

        BudgetSummary summary = summarize(itinerary);
        String currency = summary.primaryCurrency();
        BigDecimal estimated = summary.primaryTotal();

        BigDecimal actual = BigDecimal.ZERO;
        BigDecimal planned = BigDecimal.ZERO;
        for (Expense e : expensesOf(itinerary)) {
            if (e.amount() == null || !currencyOf(e).equals(currency)) {
                continue;
            }
            if (e.actual()) {
                actual = actual.add(e.amount());
            } else {
                planned = planned.add(e.amount());
            }
        }
        actual = scale(actual);
        planned = scale(planned);

        boolean explicitTravelers = travelersOverride != null && travelersOverride > 0;
        int travelers = explicitTravelers ? travelersOverride : defaultTravelers(itinerary);

        boolean comparable = limit == null || limitCurrency.equals(currency);
        BigDecimal remaining = null;
        boolean overLimit = false;
        BigDecimal overBy = null;
        if (limit != null && comparable) {
            remaining = scale(limit.subtract(estimated));
            if (estimated.compareTo(limit) > 0) {
                overLimit = true;
                overBy = scale(estimated.subtract(limit));
            }
        }

        List<CheckWarning> warnings = new ArrayList<>();
        checkBudgetLimit(
                new BudgetLimit(limit, limitCurrency, currency, comparable),
                estimated,
                actual,
                overLimit,
                overBy,
                warnings);
        checkPlannedExpenses(actual, planned, warnings);

        List<String> notes = new ArrayList<>();
        notes.add("人均按 " + travelers + " 人分摊" + (explicitTravelers ? "（调用方指定）" : "（创建者 + 成员）"));
        if (!summary.mixedCurrency()) {
            notes.add("预计总额 = 全部已填金额的费用；实际总额 = 标记为「已发生」的费用");
        }
        notes.addAll(summary.notes());

        BigDecimal perPerson = divideOrZero(estimated, travelers);
        BigDecimal perPersonActual = divideOrZero(actual, travelers);

        return new BudgetAnalysis(
                currency,
                limit == null ? null : scale(limit),
                estimated,
                planned,
                actual,
                remaining,
                comparable,
                overLimit,
                overBy,
                travelers,
                perPerson,
                perPersonActual,
                List.copyOf(warnings),
                List.copyOf(notes));
    }

    /** 应参与分摊的人数：创建者 1 人 + 成员数，至少 1。 */
    private static int defaultTravelers(Itinerary itinerary) {
        int members = itinerary.members() == null ? 0 : itinerary.members().size();
        return Math.max(1, members + 1);
    }

    private static BigDecimal divideOrZero(BigDecimal amount, int people) {
        if (people <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return amount.divide(BigDecimal.valueOf(people), 2, RoundingMode.HALF_UP);
    }

    /** 行程体检：日期缺失/倒置、费用待填写、多币种、各板块日期越界。 */
    public static ItineraryChecks check(Itinerary itinerary) {
        List<CheckWarning> warnings = new ArrayList<>();
        Plan plan = itinerary.plan();
        LocalDate depart = plan == null ? null : plan.departDate();
        LocalDate ret = plan == null ? null : plan.returnDate();

        if (depart == null) {
            warnings.add(new CheckWarning("DEPART_DATE_MISSING", "plan.departDate", "未填写出发日期"));
        }
        if (ret == null) {
            warnings.add(new CheckWarning("RETURN_DATE_MISSING", "plan.returnDate", "未填写返回日期"));
        }
        boolean inverted = depart != null && ret != null && ret.isBefore(depart);
        if (inverted) {
            warnings.add(
                    new CheckWarning(
                            "RETURN_BEFORE_DEPART",
                            "plan.returnDate",
                            "返回日期 " + ret + " 早于出发日期 " + depart));
        }
        // 区间倒置时不再做越界判断，否则每条安排都会再报一次，掩盖真正的问题
        boolean ranged = depart != null && ret != null && !inverted;

        checkExpenseRecords(itinerary, warnings);
        checkTravelDates(itinerary, warnings, depart, ret, ranged);
        for (int i = 0; i < itinerary.lodgings().size(); i++) {
            Lodging l = itinerary.lodgings().get(i);
            if (l.checkIn() != null && l.checkOut() != null && l.checkOut().isBefore(l.checkIn())) {
                warnings.add(
                        new CheckWarning(
                                "LODGING_PERIOD_INVALID",
                                "lodgings[" + i + "]",
                                "住宿「"
                                        + describe(l.name())
                                        + "」离店日期 "
                                        + l.checkOut()
                                        + " 早于入住日期 "
                                        + l.checkIn()));
            }
        }

        // V2 §3：安排级时间检查（缺失、倒置、同日重叠）
        checkActivityTimes(itinerary, warnings);
        checkScheduleFeasibility(itinerary, warnings);

        // V3 §4：行程已结束且未归档，提示可以归档（只是提示，不自动归档）
        if (!itinerary.archived() && ret != null && ret.isBefore(LocalDate.now())) {
            warnings.add(
                    new CheckWarning(
                            "TRIP_ENDED", "plan.returnDate", "返回日期 " + ret + " 已过，行程已结束，可以归档保存"));
        }

        return new ItineraryChecks(
                itinerary.id(), itinerary.version(), warnings.isEmpty(), List.copyOf(warnings));
    }

    /** 检查重复地点、安排密度和已填写的相邻交通时间。 */
    private static void checkScheduleFeasibility(Itinerary itinerary, List<CheckWarning> warnings) {
        var seen = new java.util.HashMap<String, LocalDate>();
        for (int i = 0; i < itinerary.dailySchedules().size(); i++) {
            DailySchedule day = itinerary.dailySchedules().get(i);
            var activities = day.activities();
            if (activities.size() > 5) {
                warnings.add(
                        new CheckWarning(
                                "DENSE_DAY",
                                "dailySchedules[" + i + "]",
                                "当天有 " + activities.size() + " 项安排，建议核对停留和交通时间"));
            }
            for (int j = 0; j < activities.size(); j++) {
                var activity = activities.get(j);
                String key =
                        activity.location() == null || activity.location().isBlank()
                                ? activity.title()
                                : activity.location();
                if (key != null && !key.isBlank()) {
                    key = key.strip().toLowerCase(java.util.Locale.ROOT);
                    if (seen.containsKey(key)) {
                        warnings.add(
                                new CheckWarning(
                                        "REPEATED_PLACE",
                                        "dailySchedules[" + i + "].activities[" + j + "]",
                                        "地点「" + key + "」已出现过，请确认是否重复游览"));
                    } else {
                        seen.put(key, day.date());
                    }
                }
                if (j == 0 || day.date() == null) {
                    continue;
                }
                var previous = activities.get(j - 1);
                if (previous.endTime() == null || activity.startTime() == null) {
                    continue;
                }
                String from =
                        previous.location() == null || previous.location().isBlank()
                                ? previous.title()
                                : previous.location();
                String to =
                        activity.location() == null || activity.location().isBlank()
                                ? activity.title()
                                : activity.location();
                if (from == null || to == null || from.equals(to)) {
                    continue;
                }
                for (var transport : itinerary.transports()) {
                    if (!day.date().equals(transport.date())
                            || !from.equals(transport.from())
                            || !to.equals(transport.to())
                            || transport.departTime() == null
                            || transport.arriveTime() == null) {
                        continue;
                    }
                    try {
                        var departure = java.time.LocalTime.parse(transport.departTime());
                        var arrival = java.time.LocalTime.parse(transport.arriveTime());
                        if (departure.isBefore(previous.endTime())
                                || arrival.isAfter(activity.startTime())
                                || arrival.isBefore(departure)) {
                            warnings.add(
                                    new CheckWarning(
                                            "TRANSPORT_GAP",
                                            "dailySchedules[" + i + "].activities[" + j + "]",
                                            "「" + from + "」到「" + to + "」的已填交通时间与活动安排不衔接"));
                        }
                    } catch (java.time.format.DateTimeParseException ignored) {
                        // 自由文本交通时间无法可靠比较。
                    }
                }
            }
        }
    }

    /**
     * 安排级时间检查。
     *
     * <p>三条规则：
     *
     * <ul>
     *   <li><b>缺失</b>：只看「整天都没有任何一项填了起止时间」的情况，避免历史数据 逐条刷屏。已有自由文本时间（如「上午」）的日程不视为缺失，那是有意的模糊安排。
     *   <li><b>倒置</b>：结束早于开始。写入时已拦截，这里兜住历史数据。
     *   <li><b>重叠</b>：同日两项的区间相交。用扫描线找出「与当前最晚结束项重叠」的对， 既不会漏报，也不会把 n 项互相重叠展开成 n² 条提示。 首尾相接（前一项 12:00
     *       结束、后一项 12:00 开始）不算重叠。
     * </ul>
     */
    private static void checkActivityTimes(Itinerary itinerary, List<CheckWarning> warnings) {
        List<DailySchedule> days = itinerary.dailySchedules();
        for (int dayIndex = 0; dayIndex < days.size(); dayIndex++) {
            DailySchedule day = days.get(dayIndex);
            List<DailyActivity> acts = day.activities();
            if (acts.isEmpty()) {
                continue;
            }
            String dayPath = "dailySchedules[" + dayIndex + "]";

            int missing = 0;
            boolean anyTimed = false;
            for (int i = 0; i < acts.size(); i++) {
                DailyActivity a = acts.get(i);
                if (a.timeInverted()) {
                    warnings.add(
                            new CheckWarning(
                                    "ACTIVITY_TIME_INVALID",
                                    dayPath + ".activities[" + i + "].endTime",
                                    "安排「"
                                            + describe(a.title())
                                            + "」（"
                                            + day.date()
                                            + "）结束时间 "
                                            + a.endTime()
                                            + " 早于开始时间 "
                                            + a.startTime()));
                }
                if (a.hasTimeRange()) {
                    anyTimed = true;
                } else if (a.time() == null || a.time().isBlank()) {
                    missing++;
                }
            }
            if (missing > 0 && !anyTimed) {
                warnings.add(
                        new CheckWarning(
                                "ACTIVITY_TIME_MISSING",
                                dayPath + ".activities",
                                day.date() + " 有 " + missing + " 项安排未填写起止时间，无法检查时间是否冲突"));
            }

            List<DailyActivity> timed = new ArrayList<>();
            for (DailyActivity a : acts) {
                if (a.hasTimeRange() && !a.timeInverted()) {
                    timed.add(a);
                }
            }
            timed.sort(
                    Comparator.comparing(DailyActivity::startTime)
                            .thenComparing(DailyActivity::endTime));
            DailyActivity latest = null;
            for (DailyActivity a : timed) {
                if (latest != null && a.startTime().isBefore(latest.endTime())) {
                    warnings.add(
                            new CheckWarning(
                                    "ACTIVITY_TIME_OVERLAP",
                                    dayPath + ".activities",
                                    day.date()
                                            + " 安排「"
                                            + describe(latest.title())
                                            + "」（"
                                            + latest.startTime()
                                            + "–"
                                            + latest.endTime()
                                            + "）与「"
                                            + describe(a.title())
                                            + "」（"
                                            + a.startTime()
                                            + "–"
                                            + a.endTime()
                                            + "）时间重叠，请确认是否需要调整"));
                }
                if (latest == null || a.endTime().isAfter(latest.endTime())) {
                    latest = a;
                }
            }
        }
    }

    // ---- 内部辅助 ----

    private static List<Expense> expensesOf(Itinerary itinerary) {
        List<Expense> expenses = itinerary.expenses();
        return expenses == null ? List.of() : expenses;
    }

    private static boolean outside(LocalDate date, LocalDate from, LocalDate to) {
        return date != null && (date.isBefore(from) || date.isAfter(to));
    }

    private static String categoryKey(String currency, String category) {
        return currency + "\u0000" + category;
    }

    /** 币种规范：去空白、转大写；缺失按默认币种。 */
    private static String currencyOf(Expense e) {
        String c = e.currency();
        return (c == null || c.isBlank()) ? DEFAULT_CURRENCY : c.strip().toUpperCase(Locale.ROOT);
    }

    /** 类别规范：去空白；缺失归入「未分类」，避免出现空标题行。 */
    private static String categoryOf(Expense e) {
        String c = e.category();
        return (c == null || c.isBlank()) ? UNCATEGORIZED : c.strip();
    }

    /** 条目最多的币种优先；平票时默认币种优先，再按字典序，保证结果稳定可断言。 */
    private static String pickPrimaryCurrency(Map<String, Integer> countByCurrency) {
        List<String> ordered = new ArrayList<>(countByCurrency.keySet());
        if (ordered.isEmpty()) {
            return DEFAULT_CURRENCY;
        }
        ordered.sort(
                Comparator.comparingInt((String c) -> countByCurrency.getOrDefault(c, 0))
                        .reversed()
                        .thenComparing((String c) -> c.equals(DEFAULT_CURRENCY) ? 0 : 1)
                        .thenComparing(Comparator.naturalOrder()));
        return ordered.get(0);
    }

    private static BigDecimal scale(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    private static String describe(String text) {
        return (text == null || text.isBlank()) ? "未命名" : text;
    }

    private static void checkPlannedExpenses(
            BigDecimal actual, BigDecimal planned, List<CheckWarning> warnings) {
        if (planned.signum() > 0 && actual.signum() > 0 && actual.compareTo(planned) > 0) {
            warnings.add(
                    new CheckWarning(
                            "BUDGET_ACTUAL_OVER_PLAN",
                            "expenses",
                            "已发生的费用（"
                                    + actual.toPlainString()
                                    + "）高于仍属预计的费用（"
                                    + planned.toPlainString()
                                    + "），原计划可能偏低"));
        }
    }

    private record BudgetLimit(
            BigDecimal amount, String limitCurrency, String expenseCurrency, boolean comparable) {}

    private static void checkBudgetLimit(
            BudgetLimit budget,
            BigDecimal estimated,
            BigDecimal actual,
            boolean overLimit,
            BigDecimal overBy,
            List<CheckWarning> warnings) {
        BigDecimal limit = budget.amount();
        String limitCurrency = budget.limitCurrency(), currency = budget.expenseCurrency();
        boolean comparable = budget.comparable();
        if (limit == null) {
            warnings.add(
                    new CheckWarning(
                            "BUDGET_LIMIT_MISSING", "plan.budgetLimit", "未设定预算上限，无法判断是否超支"));
        } else if (!comparable) {
            warnings.add(
                    new CheckWarning(
                            "BUDGET_CURRENCY_MISMATCH",
                            "plan.budgetCurrency",
                            "预算上限币种为 " + limitCurrency + "，费用主币种为 " + currency + "，未做汇率换算，差额未计算"));
        } else if (overLimit) {
            warnings.add(
                    new CheckWarning(
                            "BUDGET_OVER_LIMIT",
                            "plan.budgetLimit",
                            "预计总额 "
                                    + estimated.toPlainString()
                                    + " "
                                    + currency
                                    + " 已超预算上限 "
                                    + limit.toPlainString()
                                    + "，超出 "
                                    + overBy.toPlainString()));
        }
        if (limit != null && comparable && actual.compareTo(limit) > 0) {
            warnings.add(
                    new CheckWarning(
                            "BUDGET_ACTUAL_OVER_LIMIT",
                            "expenses",
                            "已发生费用 "
                                    + actual.toPlainString()
                                    + " "
                                    + currency
                                    + " 已超过预算上限 "
                                    + limit.toPlainString()
                                    + "，继续安排前请先确认"));
        }
    }

    private static void checkExpenseRecords(Itinerary itinerary, List<CheckWarning> warnings) {
        List<Expense> expenses = expensesOf(itinerary);
        long pending = expenses.stream().filter(e -> e.amount() == null).count();
        if (pending > 0) {
            warnings.add(
                    new CheckWarning(
                            "EXPENSE_AMOUNT_MISSING", "expenses", "有 " + pending + " 笔费用未填写金额"));
        }
        long negative =
                expenses.stream()
                        .filter(e -> e.amount() != null && e.amount().signum() < 0)
                        .count();
        if (negative > 0) {
            warnings.add(
                    new CheckWarning(
                            "EXPENSE_NEGATIVE", "expenses", "有 " + negative + " 笔费用金额为负数"));
        }
        if (expenses.isEmpty()) {
            warnings.add(new CheckWarning("NO_EXPENSE", "expenses", "尚未记录任何费用，预算为 0"));
        }
        if (summarize(itinerary).mixedCurrency()) {
            warnings.add(
                    new CheckWarning("MIXED_CURRENCY", "expenses", "存在多种币种，未做汇率换算，预算总额按币种分别给出"));
        }
    }

    private static void checkTravelDates(
            Itinerary itinerary,
            List<CheckWarning> warnings,
            LocalDate depart,
            LocalDate ret,
            boolean ranged) {
        if (ranged) {
            for (int i = 0; i < itinerary.dailySchedules().size(); i++) {
                DailySchedule day = itinerary.dailySchedules().get(i);
                if (outside(day.date(), depart, ret)) {
                    warnings.add(
                            new CheckWarning(
                                    "DAILY_OUT_OF_RANGE",
                                    "dailySchedules[" + i + "].date",
                                    "每日安排 " + day.date() + " 超出旅行时间范围 " + depart + " ~ " + ret));
                }
            }
            for (int i = 0; i < itinerary.transports().size(); i++) {
                Transport t = itinerary.transports().get(i);
                if (outside(t.date(), depart, ret)) {
                    warnings.add(
                            new CheckWarning(
                                    "TRANSPORT_OUT_OF_RANGE",
                                    "transports[" + i + "].date",
                                    "交通日期 " + t.date() + " 超出旅行时间范围 " + depart + " ~ " + ret));
                }
            }
            for (int i = 0; i < itinerary.lodgings().size(); i++) {
                Lodging l = itinerary.lodgings().get(i);
                if (outside(l.checkIn(), depart, ret) || outside(l.checkOut(), depart, ret)) {
                    warnings.add(
                            new CheckWarning(
                                    "LODGING_OUT_OF_RANGE",
                                    "lodgings[" + i + "]",
                                    "住宿「"
                                            + describe(l.name())
                                            + "」日期超出旅行时间范围 "
                                            + depart
                                            + " ~ "
                                            + ret));
                }
            }
        }
    }
}
