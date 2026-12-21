package com.travelassistant.server.service.chat;

import com.travelassistant.server.service.intent.ConversationState;
import com.travelassistant.server.service.intent.ConversationTurn;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 当前轮开始时的用户意图，在工具调用期间保持不变。 */
record PlanningContext(boolean structured, String intent, boolean collecting, boolean confirmed) {
    static PlanningContext from(ConversationState known) {
        boolean structured = Boolean.TRUE.equals(known.planning().get("_structured"));
        String intent = String.valueOf(known.planning().getOrDefault("_intent", ""));
        boolean collecting = PlanningPhase.of(known) == PlanningPhase.COLLECTING;
        boolean confirmed = intent.equals("confirm") || intent.equals("preview");
        return new PlanningContext(structured, intent, collecting, confirmed);
    }

    private enum PlanningPhase {
        IDLE,
        COLLECTING,
        GENERATED,
        NEEDS_REVIEW,
        REVISION_PENDING,
        FAILED;

        static PlanningPhase of(ConversationState state) {
            try {
                return valueOf(
                        String.valueOf(state.planning().getOrDefault("_phase", "idle"))
                                .toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException invalid) {
                return IDLE;
            }
        }
    }

    /** 仅为旧会话推断阶段。已有结构化状态时，历史回复中的措辞不能改变它。 */
    static ConversationState migrateLegacyPhase(
            ConversationState state, String text, List<ConversationTurn> history) {
        if (Boolean.TRUE.equals(state.planning().get("_structured"))
                && state.planning().containsKey("_phase")) {
            return state;
        }
        PlanningPhase oldPhase = latestPlanningPhase(history);
        boolean start = shouldStartPlanningIntake(text, oldPhase);
        if (oldPhase == PlanningPhase.IDLE
                && !start
                && !explicitQuickDraft(text)
                && !explicitPlanningConfirmation(text)) {
            return state;
        }
        Map<String, Object> planning = new LinkedHashMap<>(state.planning());
        planning.put("_structured", true);
        planning.put(
                "_phase",
                start
                        ? "collecting"
                        : oldPhase == PlanningPhase.GENERATED ? "generated" : "collecting");

        planning.putIfAbsent("_intent", legacyIntent(text, start, oldPhase));
        return new ConversationState(
                state.city(),
                state.days(),
                state.travelers(),
                state.budget(),
                state.preferences(),
                planning);
    }

    private static String legacyIntent(String text, boolean start, PlanningPhase phase) {
        if (explicitQuickDraft(text)) {
            return "preview";
        }
        if (explicitPlanningConfirmation(text)) {
            return "confirm";
        }
        if (isWeatherLookup(text)) {
            return "weather";
        }
        if (start) {
            return "start";
        }
        return phase == PlanningPhase.GENERATED && !isPlanRevision(text) ? "question" : "update";
    }

    private static boolean shouldStartPlanningIntake(String text, PlanningPhase phase) {
        if (text == null || explicitPlanningConfirmation(text)) {
            return false;
        }
        if (text.matches("(?s).*(?:不要|不用|别|无需).{0,6}(?:规划|行程|攻略|安排).*")) {
            return false;
        }
        boolean planning =
                List.of("排行程", "行程", "旅行攻略", "旅游攻略", "安排行程", "帮我安排", "规划", "怎么玩", "游玩计划").stream()
                        .anyMatch(text::contains);
        if (!planning) {
            return false;
        }
        return phase != PlanningPhase.GENERATED || !isPlanRevision(text);
    }

    private static boolean isPlanRevision(String text) {
        return text != null
                && List.of("调整", "修改", "改为", "改成", "改一下", "替换", "增减", "换一下").stream()
                        .anyMatch(text::contains);
    }

    /** 最新一条规划状态优先；旧攻略不能让新旅行请求跳过需求收集。 */
    private static PlanningPhase latestPlanningPhase(List<ConversationTurn> history) {
        if (history == null) {
            return PlanningPhase.IDLE;
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            ConversationTurn turn = history.get(i);
            if (!"assistant".equals(turn.role()) || turn.text() == null) {
                continue;
            }
            if (turn.text().contains("【攻略草案已生成】") || turn.text().contains("【草案待核对】")) {
                return PlanningPhase.GENERATED;
            }
            if (turn.text().contains("【旅行需求收集】") || turn.text().contains("【规划条件待确认】")) {
                return PlanningPhase.COLLECTING;
            }
        }
        return PlanningPhase.IDLE;
    }

    private static boolean explicitPlanningConfirmation(String text) {
        return text != null
                && List.of("确认开始规划", "确认，开始", "开始规划", "确认生成攻略", "就按这些条件", "可以开始规划").stream()
                        .anyMatch(text::contains);
    }

    static boolean explicitQuickDraft(String text) {
        return text != null
                && List.of("先出初稿", "先出个初稿", "直接出初稿", "按现有信息直接规划", "不用问，直接", "先按默认", "随便排一版")
                        .stream()
                        .anyMatch(text::contains);
    }

    private static boolean isWeatherLookup(String text) {
        return text != null
                && List.of("天气", "下雨", "降雨", "气温", "温度", "天气预报", "不下雨").stream()
                        .anyMatch(text::contains);
    }
}
