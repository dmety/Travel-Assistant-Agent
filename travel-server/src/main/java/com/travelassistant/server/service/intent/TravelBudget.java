package com.travelassistant.server.service.intent;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 对话补问和离线意图解析共用的旅行预算识别。 */
public final class TravelBudget {
    private TravelBudget() {}

    /** 把「两千」「二千五」「一万五」「1.5万」「2000元」稳稳解析成一个数；解析不了返回 null。 */
    public static BigDecimal budgetValue(String raw) {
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
    public static BigDecimal budgetFromText(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        if (text.contains("人均") || text.contains("每人")) {
            return null;
        }
        text = text.replaceAll("(?<=\\d)\\s*[kK](?![a-zA-Z])", "千");
        Matcher hint = BUDGET_HINT.matcher(text);
        Matcher money = MONEY_TOKEN.matcher(text);
        String raw = hint.find() ? hint.group(1) : money.find() ? money.group(1) : null;
        return budgetValue(raw);
    }

    private static final String AMOUNT =
            "([0-9][0-9,]*(?:\\.[0-9]+)?(?:\\s*[十百千万亿])?|[零〇一二两三四五六七八九十百千万亿]+)";
    private static final Pattern MIXED_AMOUNT = Pattern.compile("^(\\d+(?:\\.\\d+)?)([十百千万亿])$");
    private static final Pattern BUDGET_HINT =
            Pattern.compile(
                    "(?:预算|花费|费用|经费|不超过|控制在|上限|全程|全团|总价|总共)"
                            + "[^0-9零〇一二两三四五六七八九十百千万亿]{0,8}"
                            + AMOUNT
                            + "(?![0-9零〇一二两三四五六七八九十百千万亿]|\\s*[天日人晚次个位])");
    private static final Pattern MONEY_TOKEN = Pattern.compile(AMOUNT + "\\s*(?:元|块钱|块|人民币)");
}
