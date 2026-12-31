package com.travelassistant.server.service.chat;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.infrastructure.ai.DeepSeekClient;
import com.travelassistant.server.service.intent.ConversationState;
import org.junit.jupiter.api.Test;

class TripRequirementsTest {
    @Test
    void keepExplicitReturnAndDoNotTreatQuestionsAsCommands() {
        var mapper = new ObjectMapper();
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"start\",\"city\":\"武汉\",\"days\":1,\"departDate\":\"2027-01-16\",\"returnDate\":\"2027-01-16\"}",
                        "{\"intent\":\"update\",\"days\":3}",
                        "invalid");
        var old =
                TripRequirements.update(model, mapper, ConversationState.empty(), "武汉1月16日出发，当天返程");
        var longer = TripRequirements.update(model, mapper, old, "改成三天");
        assertThat(longer.days()).isEqualTo(3);
        assertThat(longer.planning()).containsEntry("returnDate", "2027-01-16");
        var question = TripRequirements.update(model, mapper, longer, "改成武汉两日游可以吗？");
        assertThat(question.days()).isEqualTo(3);
        assertThat(question.planning()).containsEntry("_intent", "question");
    }

    @Test
    void retainsExplicitTripEvenWhenExtractionFailsOrOnlyReturnsBudget() throws Exception {
        var mapper = new ObjectMapper();
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn("invalid", "{\"intent\":\"confirm\",\"budget\":1000}");
        for (int i = 0; i < 2; i++) {
            var state =
                    TripRequirements.update(
                            model,
                            mapper,
                            ConversationState.empty(),
                            "请直接生成武汉一日游草案，2027年1月16日，2人，总预算1000元，市内地铁出行，必去长江大桥，其他景点随意，不需要住宿。确认开始规划。");
            assertThat(state.city()).isEqualTo("武汉");
            assertThat(state.days()).isEqualTo(1);
            assertThat(state.travelers()).isEqualTo(2);
            assertThat(state.budget()).isEqualByComparingTo("1000");
            assertThat(state.planning()).containsEntry("departDate", "2027-01-16");
            var details = mapper.valueToTree(state.planning()).path("details");
            assertThat(details.path("mustVisit").get(0).asText()).isEqualTo("长江大桥");
            assertThat(details.path("transportMode").asText()).isEqualTo("TRANSIT");
            assertThat(details.path("budgetScope").asText()).isEqualTo("group_total");
            assertThat(details.path("lodgingPreference").asText()).isEqualTo("不需要住宿");
        }
    }

    @Test
    void revisionUpdatesLegacyWebDatesAndToolArguments() throws Exception {
        var mapper = new ObjectMapper();
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn("{\"intent\":\"preview\",\"days\":1}");
        var old =
                new ConversationState(
                        "武汉",
                        1,
                        2,
                        null,
                        java.util.List.of(),
                        java.util.Map.of(
                                "days",
                                1,
                                "departDate",
                                "2027-01-16",
                                "returnDate",
                                "2027-01-16",
                                "details",
                                java.util.Map.of("mustVisit", java.util.List.of("长江大桥"))));
        var updated = TripRequirements.update(model, mapper, old, "改成武汉三日游，必去长江大桥，请直接重新生成三天的草案。");
        assertThat(updated.days()).isEqualTo(3);
        assertThat(updated.planning())
                .doesNotContainKey("days")
                .containsEntry("returnDate", "2027-01-18");
        var args =
                mapper.readTree(
                        new PlanningArguments(mapper)
                                .inheritPlanning(
                                        "{\"days\":1,\"returnDate\":\"2027-01-16\"}", updated));
        assertThat(args.path("days").asInt()).isEqualTo(3);
        assertThat(args.path("returnDate").asText()).isEqualTo("2027-01-18");
        assertThat(args.at("/details/mustVisit/0").asText()).isEqualTo("长江大桥");
    }

    @Test
    void firstTripCannotBypassCollectionWhenModelCallsItAnUpdate() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn("{\"intent\":\"update\",\"city\":\"武汉\",\"days\":3}");
        var result =
                TripRequirements.update(
                        model, new ObjectMapper(), ConversationState.empty(), "我要去武汉玩3天");
        assertThat(result.planning()).containsEntry("_phase", "collecting");
    }

    @Test
    void shortAnswerUsesPendingQuestionAndConfirmedValuesSurvivePlanningConfirmation() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"update\",\"details\":{\"budgetScope\":\"group_total\",\"seniors\":0,\"children\":0}}",
                        "{\"intent\":\"question\"}");
        var old =
                new ConversationState(
                        "武汉",
                        3,
                        1,
                        new java.math.BigDecimal("1000"),
                        java.util.List.of(),
                        java.util.Map.of(
                                "_structured",
                                true,
                                "_phase",
                                "collecting",
                                "_lastQuestion",
                                "预算口径和老人和儿童人数？",
                                "details",
                                java.util.Map.of("origin", "黄石", "transportPreference", "由助手安排"),
                                "departDate",
                                "2026-11-30"));
        var updated =
                TripRequirements.update(
                        model,
                        new ObjectMapper(),
                        old,
                        "总额，0",
                        java.util.List.of(
                                new com.travelassistant.server.service.intent.ConversationTurn(
                                        "assistant", "预算口径和老人和儿童人数？")));
        var confirmed = TripRequirements.update(model, new ObjectMapper(), updated, "出方案");
        assertThat(confirmed.planning()).containsEntry("_intent", "confirm");
        assertThat(TripRequirements.summary(confirmed))
                .contains("关键条件已齐", "全团预算1000元", "老人0位", "儿童0位");
        verify(model, atLeastOnce()).complete(anyString(), contains("上轮补问=预算口径和老人和儿童人数？"));
    }

    @Test
    void youngSoloAdultDoesNotBecomeInterestAndBudgetScopeDoesNotBlock() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"update\",\"travelers\":1,\"budget\":1000,\"preferences\":[\"年轻人\"]}");
        var updated =
                TripRequirements.update(
                        model,
                        new ObjectMapper(),
                        ConversationState.empty(),
                        "就我一个人，预算1000元，我是年轻人");
        assertThat(updated.preferences()).doesNotContain("年轻人");
        assertThat(TripRequirements.summary(updated)).doesNotContain("预算口径（全团总额还是人均）", "老人和儿童人数");
    }

    @Test
    void unbookedHotelAreaDoesNotBecomeConfirmedRouteEndpoint() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn("{\"intent\":\"update\",\"details\":{\"hotel\":\"王府井附近\"}}");
        var next =
                TripRequirements.update(
                        model, new ObjectMapper(), ConversationState.empty(), "酒店未订，住王府井附近");
        var detail = (java.util.Map<?, ?>) next.planning().get("details");
        assertThat(detail.containsKey("hotel")).isFalse();
        assertThat(detail.get("lodgingPreference")).isEqualTo("王府井附近");
    }

    @Test
    void explicitRestOnlyRevisionSurvivesIncompleteModelPatch() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString())).thenReturn("{\"intent\":\"update\"}");
        var old =
                new ConversationState(
                        "北京",
                        3,
                        3,
                        null,
                        java.util.List.of(),
                        java.util.Map.of(
                                "_structured",
                                true,
                                "_phase",
                                "generated",
                                "details",
                                java.util.Map.of(
                                        "mustVisit",
                                        java.util.List.of("故宫"),
                                        "localTransportPreference",
                                        "TAXI")));
        var next =
                TripRequirements.update(
                        model, new ObjectMapper(), old, "首末日都只安排车站往返和酒店休息，删除天坛和世界公园，只保留12月6日故宫");
        var detail = (java.util.Map<?, ?>) next.planning().get("details");
        assertThat(detail.get("restDays")).isEqualTo(java.util.List.of(1, 3));
        assertThat(detail.get("onlyMustVisit")).isEqualTo(true);
        assertThat(detail.get("localTransportPreference")).isEqualTo("TAXI");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(
            strings = {"12月6日是周日，故宫就安排12月6日。确认开始规划", "只保留12月6日故宫。确认开始规划"})
    void assigningPalaceDateDoesNotMoveDepartureDate(String message) {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"confirm\",\"departDate\":\"2026-12-06\",\"details\":{\"visitDays\":{\"故宫\":1}}}");
        var old =
                new ConversationState(
                        "北京",
                        3,
                        3,
                        null,
                        java.util.List.of(),
                        java.util.Map.of(
                                "_structured",
                                true,
                                "_phase",
                                "collecting",
                                "departDate",
                                "2026-12-05",
                                "returnDate",
                                "2026-12-07",
                                "details",
                                java.util.Map.of("mustVisit", java.util.List.of("故宫"))));
        var next = TripRequirements.update(model, new ObjectMapper(), old, message);
        assertThat(next.planning())
                .containsEntry("departDate", "2026-12-05")
                .containsEntry("returnDate", "2026-12-07");
        assertThat(
                        ((java.util.Map<?, ?>) next.planning().get("details"))
                                .get("visitDays")
                                .toString())
                .contains("故宫=2");
    }

    @Test
    void parentsAloneDoNotConfirmSeniorCount() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn("{\"intent\":\"update\",\"details\":{\"seniors\":2}}");
        var state =
                TripRequirements.update(
                        model, new ObjectMapper(), ConversationState.empty(), "带爸妈去北京");
        assertThat(((java.util.Map<?, ?>) state.planning().get("details")).containsKey("seniors"))
                .isFalse();
    }

    @Test
    void extractionFailureCannotReplayOldConfirmationAndNewTripClearsSnapshot() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn("invalid", "{\"intent\":\"start\",\"city\":\"上海\"}");
        var old =
                new ConversationState(
                        "北京",
                        3,
                        2,
                        null,
                        java.util.List.of(),
                        java.util.Map.of(
                                "_structured",
                                true,
                                "_phase",
                                "generated",
                                "_intent",
                                "confirm",
                                "_planContext",
                                java.util.Map.of("version", 1)));
        var safe = TripRequirements.update(model, new ObjectMapper(), old, "解释一下");
        assertThat(safe.planning())
                .containsEntry("_intent", "question")
                .containsKey("_planContext");
        var fresh = TripRequirements.update(model, new ObjectMapper(), safe, "重新去上海");
        assertThat(fresh.planning()).doesNotContainKey("_planContext");
    }

    @Test
    void updatingRequirementsMarksExistingPlanAsStale() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn("{\"intent\":\"update\",\"travelers\":3}");
        var old =
                new ConversationState(
                        "北京",
                        3,
                        2,
                        null,
                        java.util.List.of(),
                        java.util.Map.of(
                                "_structured",
                                true,
                                "_phase",
                                "generated",
                                "_planContext",
                                java.util.Map.of("version", 1)));
        var revised = TripRequirements.update(model, new ObjectMapper(), old, "改成3人");
        assertThat(revised.planning()).containsEntry("_phase", "revision_pending");
        verify(model)
                .complete(
                        anyString(),
                        org.mockito.ArgumentMatchers.argThat(
                                input -> !input.contains("_planContext")));
    }

    @Test
    void confirmedAmountsMergeAndNewPartyClearsOnlyOldTotals() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"update\",\"details\":{\"confirmedGroupCosts\":{\"D1-lunch\":120}}}",
                        "{\"intent\":\"update\",\"details\":{\"confirmedGroupCosts\":{\"D1-dinner\":200}}}",
                        "{\"intent\":\"update\",\"travelers\":3,\"details\":{\"confirmedGroupCosts\":{\"D1-lunch\":180}}}");
        var m = new ObjectMapper();
        var s = ConversationState.empty();
        s = TripRequirements.update(model, m, s, "午餐已付120");
        s = TripRequirements.update(model, m, s, "晚餐已付200");
        assertThat(
                        ((java.util.Map<?, ?>)
                                        ((java.util.Map<?, ?>) s.planning().get("details"))
                                                .get("confirmedGroupCosts"))
                                .size())
                .isEqualTo(2);
        s = TripRequirements.update(model, m, s, "改3人，午餐实际180");
        var costs =
                (java.util.Map<?, ?>)
                        ((java.util.Map<?, ?>) s.planning().get("details"))
                                .get("confirmedGroupCosts");
        assertThat(costs.size()).isEqualTo(1);
        assertThat(costs.get("D1-lunch")).isEqualTo(new java.math.BigDecimal("180"));
    }

    @Test
    void dateWeatherAndBudgetSurviveUnrelatedUpdatesAndHistoryTrimming() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"start\",\"city\":\"大同\",\"days\":5}",
                        "{\"intent\":\"weather\",\"weatherRequest\":\"连续3天无雨\",\"details\":{\"origin\":\"武汉\",\"includeWeather\":true}}",
                        "{\"intent\":\"update\",\"departDate\":\"2026-11-20\",\"travelers\":2,\"budget\":10000,\"details\":{\"budgetScope\":\"group_total\",\"transportMode\":\"TRANSIT\",\"seniors\":0,\"children\":0,\"mobility\":\"无\"}}",
                        "{\"intent\":\"update\",\"details\":{\"lodgingPreference\":\"当地特色\",\"dietaryRestrictions\":[]}}");
        var s = ConversationState.empty();
        var mapper = new ObjectMapper();
        for (String text : java.util.List.of("去大同五天", "武汉出发，按天气选日", "20号出发，两人全团预算一万元", "特色住宿无忌口")) {
            s = TripRequirements.update(model, mapper, s, text);
        }
        assertThat(s.city()).isEqualTo("大同");
        assertThat(s.days()).isEqualTo(5);
        assertThat(s.travelers()).isEqualTo(2);
        assertThat(s.planning())
                .containsEntry("departDate", "2026-11-20")
                .containsEntry("weatherRequest", "连续3天无雨");
        assertThat(((java.util.Map<?, ?>) s.planning().get("details")).get("includeWeather"))
                .isEqualTo(true);
        assertThat(((java.util.Map<?, ?>) s.planning().get("details")).get("origin"))
                .isEqualTo("武汉");
        assertThat(TripRequirements.summary(s)).contains("当地特色", "关键条件已齐");
    }

    @Test
    void ambiguousBudgetDoesNotBecomeGroupTotalAndSummaryAsksForMissingInputs() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"start\",\"city\":\"北京\",\"days\":2,\"travelers\":2,\"budget\":1000,"
                                + "\"details\":{\"origin\":\"上海\",\"mustVisit\":[\"故宫\",\"长城\"],\"budgetScope\":\"group_total\"}}");

        var state =
                TripRequirements.update(
                        model,
                        new ObjectMapper(),
                        ConversationState.empty(),
                        "我想去北京玩两天，2个人，预算1000元，从上海出发，想去故宫和长城。");
        String summary = TripRequirements.summary(state);
        var details = (java.util.Map<?, ?>) state.planning().get("details");

        assertThat(details.get("budgetScope")).isNull();
        assertThat(summary)
                .contains(
                        "预算1000元（口径待确认）",
                        "预算口径（全团总额还是人均）",
                        "出发日期或大致月份",
                        "交通方式",
                        "老人和儿童人数",
                        "必去[故宫, 长城]")
                .doesNotContain("全团预算1000元");
    }

    @Test
    void budgetScopeRequiresExplicitWordsAndNormalizesExplicitTotalOrPerPerson() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"start\",\"city\":\"北京\",\"days\":2,\"travelers\":2,\"budget\":1000,"
                                + "\"details\":{\"budgetScope\":\"per_person\"}}",
                        "{\"intent\":\"start\",\"city\":\"北京\",\"days\":2,\"travelers\":2,\"budget\":1000,"
                                + "\"details\":{\"budgetScope\":\"group_total\"}}");
        var mapper = new ObjectMapper();

        var perPerson =
                TripRequirements.update(
                        model, mapper, ConversationState.empty(), "北京两天两人，预算每人1000元");
        var total =
                TripRequirements.update(
                        model, mapper, ConversationState.empty(), "北京两天两人，预算两人总共1000元");
        var perPersonDetails = (java.util.Map<?, ?>) perPerson.planning().get("details");
        var totalDetails = (java.util.Map<?, ?>) total.planning().get("details");

        assertThat(perPersonDetails.get("budgetScope")).isEqualTo("per_person");
        assertThat(totalDetails.get("budgetScope")).isEqualTo("group_total");
        assertThat(TripRequirements.summary(perPerson)).contains("人均预算1000元（2人折合全团2000元）");
        assertThat(TripRequirements.summary(total)).contains("全团预算1000元");
    }

    @Test
    void partyPresenceBooleansNormalizeToCountsBeforePlanning() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"start\",\"city\":\"北京\",\"days\":2,\"travelers\":2,"
                                + "\"details\":{\"seniors\":false,\"children\":false}}",
                        "{\"intent\":\"update\",\"details\":{\"seniors\":true}}");
        var mapper = new ObjectMapper();
        var state =
                TripRequirements.update(
                        model, mapper, ConversationState.empty(), "两人去北京玩两天，没有老人儿童");
        var details = (java.util.Map<?, ?>) state.planning().get("details");
        assertThat(details.get("seniors")).isEqualTo(0);
        assertThat(details.get("children")).isEqualTo(0);
        assertThat(TripRequirements.summary(state))
                .contains("老人0位", "儿童0位")
                .doesNotContain("false");

        state = TripRequirements.update(model, mapper, state, "有老人同行");
        details = (java.util.Map<?, ?>) state.planning().get("details");
        assertThat(details.containsKey("seniors")).isFalse();
        assertThat(TripRequirements.summary(state)).contains("老人和儿童人数");
    }

    @Test
    void exclusionsPersistAcrossLaterUpdates() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"update\",\"details\":{\"excludedAttractionIds\":[\"觉山寺塔\"],\"mustVisit\":[\"云冈石窟\"]}}",
                        "{\"intent\":\"update\",\"travelers\":3}");
        var mapper = new ObjectMapper();
        var s = TripRequirements.update(model, mapper, ConversationState.empty(), "不去觉山寺塔，改去云冈石窟");
        s = TripRequirements.update(model, mapper, s, "改成3人");
        assertThat(TripRequirements.summary(s)).contains("不去[觉山寺塔]", "必去[云冈石窟]", "3人");
    }

    @Test
    void chineseBudgetInPatchAndRawTextFallback() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        // 模型返回中文字符串；以及模型完全漏掉 budget 字段（实测「预算两千」丢失的场景）。
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"start\",\"city\":\"武当山\",\"days\":4,\"budget\":\"两千\"}",
                        "{\"intent\":\"start\",\"city\":\"武当山\",\"days\":4}",
                        "{\"intent\":\"start\",\"city\":\"武当山\",\"days\":4}");
        var m = new ObjectMapper();
        assertThat(
                        TripRequirements.update(model, m, ConversationState.empty(), "武当山四日，预算两千")
                                .budget())
                .isEqualByComparingTo("2000");
        assertThat(
                        TripRequirements.update(model, m, ConversationState.empty(), "武当山四日，预算两千")
                                .budget())
                .isEqualByComparingTo("2000");
        // 数字字符串也要接住
        assertThat(TripRequirements.update(model, m, ConversationState.empty(), "预算2000元").budget())
                .isEqualByComparingTo("2000");
    }

    @Test
    void commonAmountExpressionsParseDeterministically() {
        assertThat(TripRequirements.budgetFromText("预算两千")).isEqualByComparingTo("2000");
        assertThat(TripRequirements.budgetFromText("预算一万五")).isEqualByComparingTo("15000");
        assertThat(TripRequirements.budgetFromText("预算1.5万")).isEqualByComparingTo("15000");
        assertThat(TripRequirements.budgetFromText("预算2千")).isEqualByComparingTo("2000");
        assertThat(TripRequirements.budgetFromText("花费五千块")).isEqualByComparingTo("5000");
        assertThat(TripRequirements.budgetFromText("全团预算 3,000 元")).isEqualByComparingTo("3000");
        assertThat(TripRequirements.budgetFromText("不超过八百")).isEqualByComparingTo("800");
        assertThat(TripRequirements.budgetFromText("预算二万三")).isEqualByComparingTo("23000");
        assertThat(TripRequirements.budgetFromText("预算一千二")).isEqualByComparingTo("1200");
        assertThat(TripRequirements.budgetFromText("预算一百零八元")).isEqualByComparingTo("108");
    }

    @Test
    void ambiguousRangesAndNonMonetaryNumbersAreNotGuessed() {
        assertThat(TripRequirements.budgetFromText("预算两三千")).isNull();
        assertThat(TripRequirements.budgetFromText("预算大概四五千")).isNull();
        assertThat(TripRequirements.budgetFromText("人均两千")).isNull();
        assertThat(TripRequirements.budgetFromText("每人两千块")).isNull();
        assertThat(TripRequirements.budgetFromText("预算不多，先看看")).isNull();
        assertThat(TripRequirements.budgetFromText("武当山四日，三个人")).isNull();
        assertThat(TripRequirements.budgetFromText("预算，四天后再说")).isNull();
        assertThat(TripRequirements.budgetFromText("这个月花了三天")).isNull();
    }

    @Test
    void budgetSurvivesUpdatesAndResetsOnFreshStart() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(true);
        when(model.complete(anyString(), anyString()))
                .thenReturn(
                        "{\"intent\":\"update\",\"budget\":10000}",
                        "{\"intent\":\"update\",\"city\":\"大理\"}",
                        "{\"intent\":\"start\",\"city\":\"大理\"}");
        var m = new ObjectMapper();
        var s = TripRequirements.update(model, m, ConversationState.empty(), "20号出发，两人一万元");
        assertThat(s.budget()).isEqualByComparingTo("10000");
        s = TripRequirements.update(model, m, s, "改去大理");
        assertThat(s.budget()).isEqualByComparingTo("10000");
        s = TripRequirements.update(model, m, s, "重新规划");
        assertThat(s.budget()).isNull();
    }

    @Test
    void rawTextFallbackWorksEvenWhenModelIsUnavailable() {
        var model = mock(DeepSeekClient.class);
        when(model.configured()).thenReturn(false);
        var s =
                TripRequirements.update(
                        model, new ObjectMapper(), ConversationState.empty(), "武当山四日，预算两千");
        assertThat(s.budget()).isEqualByComparingTo("2000");
    }
}
