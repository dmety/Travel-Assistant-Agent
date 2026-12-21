package com.travelassistant.server.service.itinerary;

import com.travelassistant.server.domain.itinerary.DailyActivity;
import com.travelassistant.server.domain.itinerary.DailySchedule;
import com.travelassistant.server.domain.itinerary.Expense;
import com.travelassistant.server.domain.itinerary.Lodging;
import com.travelassistant.server.domain.itinerary.Plan;
import java.util.List;

/** 写入前校验行程日期、活动时间、住宿和费用。 */
final class ItineraryValidation {
    private ItineraryValidation() {}

    /** 费用金额必须为非负数（缺陷 D-4：此前可为负，会污染预算汇总）。 */
    static void validateNonNegativeAmounts(List<Expense> expenses) {
        for (Expense e : expenses) {
            if (e.amount() != null && e.amount().signum() < 0) {
                throw new InvalidItineraryException(
                        "费用金额不能为负数："
                                + e.amount().toPlainString()
                                + "（"
                                + describe(e.category())
                                + "）");
            }
        }
    }

    /**
     * 安排结束时间不能早于开始时间（V2 第 3 节）。写入时拦截硬错误。
     *
     * <p>「超出旅行范围」和「同日重叠」只做体检提示、不拦截写入：前者可能是有意的 跨天交通安排，后者需要用户自己判断是否真的要调整顺序，服务端直接拒绝会挡掉
     * 正在编辑中的中间状态（例如先把上下午调换位置）。倒置则是纯笔误，没有合理解释。
     */
    static void validateActivityTimes(List<DailySchedule> daily) {
        for (DailySchedule day : daily) {
            for (DailyActivity a : day.activities()) {
                if (a.timeInverted()) {
                    throw new InvalidItineraryException(
                            "安排「"
                                    + describe(a.title())
                                    + "」（"
                                    + day.date()
                                    + "）的结束时间 "
                                    + a.endTime()
                                    + " 早于开始时间 "
                                    + a.startTime());
                }
            }
        }
    }

    /** 住宿离店日期不能早于入住日期（缺陷 D-5：此前会落出负时长）。 */
    static void validateLodgingPeriods(List<Lodging> lodgings) {
        for (Lodging l : lodgings) {
            if (l.checkIn() != null && l.checkOut() != null && l.checkOut().isBefore(l.checkIn())) {
                throw new InvalidItineraryException(
                        "离店日期不能早于入住日期："
                                + l.checkIn()
                                + " → "
                                + l.checkOut()
                                + "（"
                                + describe(l.name())
                                + "）");
            }
        }
    }

    /**
     * 返回日期不能早于出发日期（V1 第 5 节「时间检查」）。
     *
     * <p>在写入时拦截，而不是只在体检接口里提示：错误数据一旦落盘，后续每次汇总都要重新解释它。 允许任一日期为空，缺失由体检接口提示「未填写」。
     */
    static void validatePlanPeriod(Plan plan) {
        if (plan == null || plan.departDate() == null || plan.returnDate() == null) {
            return;
        }
        if (plan.returnDate().isBefore(plan.departDate())) {
            throw new InvalidItineraryException(
                    "返回日期不能早于出发日期：" + plan.departDate() + " → " + plan.returnDate());
        }
    }

    static String describe(String text) {
        return text == null || text.isBlank() ? "未命名" : text;
    }
}
