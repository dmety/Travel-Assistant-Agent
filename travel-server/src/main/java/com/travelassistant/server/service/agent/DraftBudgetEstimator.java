package com.travelassistant.server.service.agent;

import com.travelassistant.server.domain.attraction.Attraction;
import com.travelassistant.server.domain.attraction.PlaceholderValues;
import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 只汇总可核验的票价，未知费用单独计数。 */
final class DraftBudgetEstimator {
    private DraftBudgetEstimator() {}

    private static final Pattern AMOUNT = Pattern.compile("(\\d+(?:\\.\\d+)?)");

    static DraftBudgetEstimate estimate(
            PlanningRequest request, List<Attraction> selected, List<DraftCheck> checks) {
        BigDecimal subtotal = BigDecimal.ZERO;
        int unknown = 0;
        for (Attraction attraction : selected) {
            BigDecimal known = knownTicket(attraction);
            if (known == null) {
                unknown++;
            } else {
                subtotal = subtotal.add(known);
            }
        }
        boolean travelersMissing = request.travelers() == null || request.travelers() <= 0;
        int travelers = travelersMissing ? 1 : request.travelers();
        BigDecimal total = subtotal.multiply(BigDecimal.valueOf(travelers));
        BigDecimal budget = request.budget();
        String currency = request.currencyOrDefault();

        String verdict;
        String message;
        if (budget == null) {
            verdict = "NO_BUDGET";
            message = "未提供预算上限，无法核对是否超支";
            checks.add(new DraftCheck("NO_BUDGET", "INFO", "budget", message, "填写 budget 后重新生成草案"));
        } else if (budget.signum() <= 0) {
            verdict = "INVALID_BUDGET";
            message = "预算上限不是正数，无法核对是否超支";
        } else if (total.compareTo(budget) > 0) {
            verdict = "EXCEEDS_LIMIT";
            message =
                    "仅按已核验门票计算就已超预算：小计 "
                            + total.toPlainString()
                            + " "
                            + currency
                            + " > 上限 "
                            + budget.toPlainString()
                            + " "
                            + currency;
            checks.add(
                    new DraftCheck(
                            "BUDGET_EXCEEDS_LIMIT",
                            "HIGH",
                            "budget",
                            message,
                            "提高预算、减少景点，或核实票价后再确认保存"));
        } else if (unknown > 0 || travelersMissing) {
            verdict = "CANNOT_DETERMINE";
            message =
                    "已核验门票小计 "
                            + total.toPlainString()
                            + " "
                            + currency
                            + " 未超过上限，但仍有 "
                            + unknown
                            + " 个景点票价未经官方核验"
                            + (travelersMissing ? "、同行人数未提供" : "")
                            + "，无法判定总花费是否超支";
            if (unknown > 0) {
                checks.add(
                        new DraftCheck(
                                "UNKNOWN_TICKET_PRICE",
                                "MEDIUM",
                                "budget",
                                "有 " + unknown + " 个景点票价未知或未核验，未计入预算粗估",
                                "核实票价后再判断；未知不等于免费"));
            }
        } else {
            verdict = "WITHIN_KNOWN_SCOPE";
            message = "已核验门票小计 " + total.toPlainString() + " " + currency + " 未超过上限（仅门票口径）";
        }
        String scope =
                "统计范围：仅已核验且能解析出金额的门票，按 "
                        + travelers
                        + " 人计；"
                        + (travelersMissing ? "人数未提供，按 1 人保守估算；" : "")
                        + "不含交通、住宿、餐饮，未知票价未计入。";
        return new DraftBudgetEstimate(
                currency,
                budget,
                request.travelers(),
                subtotal,
                total,
                unknown,
                verdict,
                message + "。" + scope);
    }

    /** 只有状态可信且金额可解析的票价才参与估算；「免费」按 0 计。 */
    private static BigDecimal knownTicket(Attraction attraction) {
        String status = attraction.ticketStatus();
        boolean trusted =
                status != null
                        && ("verified".equalsIgnoreCase(status)
                                || "confirmed".equalsIgnoreCase(status));
        String ticket = PlaceholderValues.clean(attraction.ticket());
        if (!trusted || ticket == null) {
            return null;
        }
        if (ticket.contains("免费")) {
            return BigDecimal.ZERO;
        }
        Matcher matcher = AMOUNT.matcher(ticket);
        if (!matcher.find()) {
            return null;
        }
        try {
            return new BigDecimal(matcher.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
