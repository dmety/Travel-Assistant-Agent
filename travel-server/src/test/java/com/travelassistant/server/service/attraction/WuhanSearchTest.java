package com.travelassistant.server.service.attraction;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.repository.AttractionStore;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

class WuhanSearchTest {
    @Test
    void missingModel() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> new WuhanVectors(java.nio.file.Path.of("target/missing-bge")))
                .isInstanceOf(java.nio.file.NoSuchFileException.class);
    }

    @Test
    void fusion() {
        Map<String, Double> scores = new HashMap<>();
        WuhanSearch.merge(scores, List.of("a", "a", "b"));
        WuhanSearch.merge(scores, List.of("c", "b"));
        assertThat(scores.get("b")).isEqualTo(2.0 / 62);
    }

    private WuhanSearch create(boolean enabled) {
        var store = new AttractionStore(new ObjectMapper(), "../data/attractions_index.json");
        store.load();
        var service = new WuhanSearch(new AttractionService(store), enabled, "../semantic");
        service.start();
        return service;
    }

    @Test
    void cityPrefixAndConstraints() {
        var store = new AttractionStore(new ObjectMapper(), "../data/attractions_index.json");
        store.load();
        var tower = store.findByName("东方明珠广播电视塔");
        assertThat(tower).isNotEmpty();
        assertThat(store.findByName("上海东方明珠")).isEqualTo(tower);
        assertThat(store.findByNameInCity("上海市 东方明珠", "上海")).isEqualTo(tower);
        assertThat(store.findByNameInCity("上海东方明珠", "武汉")).isEmpty();
        assertThat(WuhanSearch.withinBudget("待确认", 0)).isFalse();
        assertThat(WuhanSearch.withinBudget("仅外围公共区域免费", 0)).isFalse();
        assertThat(WuhanSearch.withinBudget("全日票200元/人", 50)).isFalse();
        assertThat(WuhanSearch.withinBudget("成人票50元；儿童免费", 50)).isTrue();
        assertThat(WuhanSearch.outsideHours("09:00-17:00", "2026-12-23T17:00")).isTrue();
        assertThat(WuhanSearch.outsideHours("22:00-02:00", "01:00")).isFalse();
        assertThat(WuhanSearch.outsideHours("周二至周日 09:00-17:00", "2026-12-21T10:00")).isTrue();
        assertThat(WuhanSearch.outsideHours("周二至周日 09:00-17:00", "2026-12-22T10:00")).isFalse();
    }

    private void checkEvidence(WuhanSearch service) {
        for (String q : List.of("观看野生北极熊捕食", "活火山熔岩徒步", "海边冲浪看珊瑚礁", "在冰川徒步", "乘坐宇宙飞船")) {
            assertThat(service.search("武汉", q, 5, false, null).rows()).as(q).isEmpty();
        }
        assertThat(service.search("武汉", "欢乐谷", 5, false, 50.0).rows()).isEmpty();
        assertThat(service.search("武汉", "需要湿地自然风光", 5, false, null).rows())
                .anyMatch(row -> row.get("name").toString().contains("湿地"));
        assertThat(service.search("武汉", "认识矿石和化石", 5, false, null).rows())
                .anyMatch(row -> row.get("name").toString().contains("地质"));
        assertThat(service.search("武汉", "极地动物", 5, false, null, null, "哪里能看野生北极熊捕食").rows())
                .isEmpty();
        assertThat(service.search("武汉", "武昌江滩", 5, false, null, "23:30", null).rows())
                .noneMatch(row -> "武昌江滩".equals(row.get("name")));
    }

    @Test
    void offline() {
        var service = create(false);
        try {
            checkEvidence(service);
            assertThat(service.search("北京", "散步", 5, false, null).rows()).isEmpty();
            var r = service.search("武汉市", "湖边散步", 5, true, null);
            assertThat(r.mode()).contains("关键词");
            assertThat(r.rows()).isNotEmpty().allMatch(row -> row.get("pending").equals(true));
            var reply = agent(service, null).chat("武汉哪里适合湖边散步", List.of(), null);
            assertThat(reply.source()).isEqualTo("local");
            assertThat(reply.reply()).contains("关键词", "门票");
            assertThat(agent(service, null).chat("武汉哪里可以观看野生北极熊捕食", List.of(), null).reply())
                    .contains("没有可靠候选");
        } finally {
            service.stop();
        }
    }

    private com.travelassistant.server.service.chat.ChatAgent agent(
            WuhanSearch service,
            com.travelassistant.server.infrastructure.ai.DeepSeekClient model) {
        var mapper = new ObjectMapper();
        var tools =
                new com.travelassistant.server.service.chat.ChatTools(
                        null, null, null, null, mapper, null, null);
        org.springframework.test.util.ReflectionTestUtils.setField(tools, "wuhan", service);
        var outcome =
                tools.execute(
                        "recommend_attractions_by_preference",
                        "{\"city\":\"武汉\",\"preferences\":\"湖边散步\",\"maxTicketCny\":0}");
        assertThat(outcome.summary()).contains("待确认");
        assertThat(outcome.card()).isNull();
        var capped =
                tools.execute(
                        "recommend_attractions_by_preference",
                        "{\"city\":\"武汉\",\"preferences\":\"欢乐谷\"}",
                        List.of(),
                        "门票不超过50元");
        assertThat(capped.summary()).contains("没有可靠候选");
        assertThat(capped.card()).isNull();
        return new com.travelassistant.server.service.chat.ChatAgent(model, tools, mapper);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "WUHAN_VECTOR_TEST", matches = "true")
    void nativeSearch() throws Exception {
        var service = create(true);
        try {
            for (int i = 0; i < 600 && !service.ready(); i++) Thread.sleep(100);
            assertThat(service.ready()).isTrue();
            checkEvidence(service);
            List<Long> times = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                String q = List.of("湖边散步", "带孩子看动物", "体验辛亥革命历史", "江边看夜景").get(i % 4);
                long start = System.nanoTime();
                var r = service.search("武汉", q, 5, false, null);
                times.add((System.nanoTime() - start) / 1000000);
                assertThat(r.mode()).contains("混合");
                assertThat(r.rows())
                        .hasSizeBetween(1, 5)
                        .allMatch(
                                row ->
                                        row.containsKey("ticketSource")
                                                && row.containsKey("openTimeCheckedAt"));
                if (i < 4)
                    System.out.println(q + r.rows().stream().map(x -> x.get("name")).toList());
            }
            Collections.sort(times);
            System.out.println("P95 ms " + times.get(37));
            if ("true".equals(System.getenv("WUHAN_LIVE_TEST"))) {
                var model =
                        new com.travelassistant.server.infrastructure.ai.DeepSeekClient(
                                new org.springframework.boot.web.client.RestTemplateBuilder(),
                                System.getenv("DEEPSEEK_API_KEY"),
                                System.getenv("DEEPSEEK_BASE_URL"),
                                System.getenv("DEEPSEEK_MODEL"),
                                "deepseek-flash",
                                30000);
                var reply = agent(service, model).chat("武汉哪里适合湖边散步？按偏好推荐三处，给出依据。", List.of(), null);
                assertThat(reply.trace().stream().map(t -> t.tool()))
                        .contains("recommend_attractions_by_preference");
                assertThat(reply.source()).isEqualTo("agent");
                assertThat(reply.reply()).isNotBlank();
            }
            // 只断开本测试使用的 HTTP 客户端，不停止本机共享服务。
            var vectors =
                    org.springframework.test.util.ReflectionTestUtils.getField(service, "vectors");
            var http =
                    (java.net.http.HttpClient)
                            org.springframework.test.util.ReflectionTestUtils.getField(
                                    vectors, "http");
            http.close();
            var fallback = service.search("武汉", "湖边散步", 5, false, null);
            assertThat(fallback.mode()).contains("关键词");
            assertThat(fallback.rows()).isNotEmpty();
            assertThat(service.ready()).isFalse();
        } finally {
            service.stop();
        }
    }
}
