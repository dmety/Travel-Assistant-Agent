package com.travelassistant.server.service.agent;

import java.time.LocalDate;
import java.util.List;

/** 收集缺项与日期冲突，保留用户尚未确认的字段。 */
final class DraftChecks {
    private DraftChecks() {}

    private static final String RETRY = "POST /api/agent/plan";

    static void collectQuestions(
            PlanningRequest request,
            List<DraftQuestion> questions,
            List<DraftCheck> checks,
            List<String> notices) {
        if (request.departDate() == null) {
            questions.add(
                    question(
                            "MISSING_DEPART_DATE",
                            "departDate",
                            "请填写出发日期",
                            "YYYY-MM-DD，例如 2026-11-20"));
        }
        if (request.returnDate() == null) {
            questions.add(
                    question(
                            "MISSING_RETURN_DATE", "returnDate", "请填写返回日期", "YYYY-MM-DD，不得早于出发日期"));
        }
        if (request.days() == null || request.days() <= 0) {
            if (request.dateRangeDays() == null) {
                questions.add(
                        question(
                                "MISSING_DAYS",
                                "days",
                                "请填写计划游玩天数",
                                "1~30 的整数；也可以改为填写出发与返回日期，由系统换算"));
            } else {
                notices.add("未提供游玩天数，按出发/返回日期推算为 " + request.dateRangeDays() + " 天");
            }
        } else if (request.days() > DraftAssembler.MAX_DAYS) {
            checks.add(
                    new DraftCheck(
                            "DAYS_TOO_LARGE",
                            "MEDIUM",
                            "date",
                            "游玩天数 "
                                    + request.days()
                                    + " 超过上限 "
                                    + DraftAssembler.MAX_DAYS
                                    + "，逐日草案只生成前 "
                                    + DraftAssembler.MAX_DAYS
                                    + " 天",
                            "把天数调整到 " + DraftAssembler.MAX_DAYS + " 天以内"));
        }
        if (request.travelers() == null) {
            questions.add(
                    question("MISSING_TRAVELERS", "travelers", "请填写同行人数", "正整数，用于计算人均费用与门票合计"));
        } else if (request.travelers() <= 0) {
            checks.add(
                    new DraftCheck(
                            "INVALID_TRAVELERS",
                            "HIGH",
                            "budget",
                            "同行人数为 " + request.travelers() + "，无法计算费用分摊",
                            "填写大于 0 的人数"));
        }
        if (request.budget() == null) {
            questions.add(
                    question("MISSING_BUDGET", "budget", "请填写预算上限", "数字，单位由 currency 决定（默认 CNY）"));
        } else if (request.budget().signum() <= 0) {
            checks.add(
                    new DraftCheck(
                            "INVALID_BUDGET",
                            "HIGH",
                            "budget",
                            "预算上限为 " + request.budget().toPlainString() + "，不是有效的上限",
                            "填写大于 0 的预算，或留空表示暂不核对"));
        }
    }

    private static DraftQuestion question(String code, String field, String text, String hint) {
        return new DraftQuestion(code, field, text, hint, RETRY);
    }

    static void collectDateChecks(
            PlanningRequest request, int plannedDays, List<DraftCheck> checks) {
        LocalDate depart = request.departDate();
        LocalDate ret = request.returnDate();
        if (depart == null || ret == null) {
            checks.add(
                    new DraftCheck(
                            "DATE_INCOMPLETE",
                            "INFO",
                            "date",
                            "出发日期或返回日期缺失，逐日草案不含具体日历日期",
                            "补全 departDate 与 returnDate 后重新生成草案"));
            return;
        }
        if (ret.isBefore(depart)) {
            checks.add(
                    new DraftCheck(
                            "RETURN_BEFORE_DEPART",
                            "HIGH",
                            "date",
                            "返回日期 " + ret + " 早于出发日期 " + depart,
                            "改正日期后再确认保存，否则行程接口会拒绝"));
            return;
        }
        if (depart.isBefore(LocalDate.now())) {
            checks.add(
                    new DraftCheck(
                            "DEPART_IN_PAST",
                            "MEDIUM",
                            "date",
                            "出发日期 " + depart + " 早于今天，请确认是否写错了年份",
                            "核对出发日期"));
        }
        Integer span = request.dateRangeDays();
        if (span != null
                && request.days() != null
                && request.days() > 0
                && !request.days().equals(span)) {
            checks.add(
                    new DraftCheck(
                            "DAYS_DATE_MISMATCH",
                            "MEDIUM",
                            "date",
                            "游玩天数 " + request.days() + " 与日期区间（含首尾 " + span + " 天）不一致",
                            "统一 days 与日期区间，逐日草案以 days 为准"));
        }
        if (span != null && plannedDays > span) {
            checks.add(
                    new DraftCheck(
                            "DRAFT_DAY_OUT_OF_RANGE",
                            "HIGH",
                            "date",
                            "逐日草案共 " + plannedDays + " 天，超过日期区间 " + span + " 天，超出的天没有具体日期",
                            "缩短 days 或把 returnDate 往后调"));
        }
    }
}
