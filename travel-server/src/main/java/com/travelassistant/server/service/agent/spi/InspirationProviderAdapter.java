package com.travelassistant.server.service.agent.spi;

import static com.travelassistant.server.service.agent.spi.ProviderMapping.facts;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.result;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.text;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.values;

import com.travelassistant.server.domain.attraction.Attraction;
import com.travelassistant.server.repository.AttractionStore;
import com.travelassistant.server.service.map.MapTools;
import com.travelassistant.server.service.place.RatingOrder;
import com.travelassistant.server.service.place.ReviewLinks;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 优先从景点库选择主题候选，缺少本地资料时查询地图。 */
final class InspirationProviderAdapter {
    private InspirationProviderAdapter() {}

    private static final int INSPIRATION_LIMIT = 8;

    /** 信封 advice 不带景点名与票价：候选明细全部走 CONTENT fact 由前端渲染。 */
    private static final String INSPIRATION_ADVICE = "已按知识库评分排序挑选主题候选，票价原文与开放时间见结构化内容，以景区公告为准。";

    /** 库外实时检索的 advice 同样无数字无断言：地图快照没有等级票价，说了就是编造。 */
    private static final String LIVE_ADVICE =
            "已按地图实时检索整理候选并按地图评分排序（无评分的排后面），" + "等级、票价与营业信息地图未提供，请以景区官方信息为准，明细见结构化内容。";

    static AgentResult invoke(AttractionStore store, MapTools mapTools, AgentContext context) {
        Map<String, Object> input = values(context);
        String city = text(input.get("city"));
        if (city == null || city.isBlank()) {
            return AgentResult.refused(facts(context), List.of("city"), "灵感推荐需要城市名");
        }
        var curated = store.curatedForCity(city);
        List<Attraction> found = curated.orElseGet(() -> store.findByCity(city));
        if (curated.isPresent() || !found.isEmpty()) {
            return localInspiration(context, city, found);
        }
        // 知识库没收录：改用地图工具层实时检索（高德主源 + 百度第二源）。
        // 等级、票价、开放时间地图关键字检索拿不到，就没有——绝不补「免费」「全天开放」。
        MapTools.ScenicResult live = mapTools.findScenicSpots(city, INSPIRATION_LIMIT);
        List<String> notices = new ArrayList<>();
        notices.add("知识库未收录「" + city + "」，已改用地图实时检索，结果未经核验；" + "等级、票价与开放时间以景区官方信息为准");
        notices.addAll(live.notices());
        if (live.spots().isEmpty()) {
            notices.add("未编造推荐");
            return new AgentResult(
                    "DEGRADED",
                    facts(context),
                    null,
                    List.of("inspiration"),
                    List.copyOf(notices),
                    new Usage(0L, 0));
        }
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("category", "INSPIRATION");
        value.put("city", city);
        value.put("total", live.spots().size());
        value.put("source", "LIVE_MAP");
        List<Map<String, Object>> items = new ArrayList<>();
        boolean amapContributed = false;
        for (MapTools.ScenicSpot spot : live.spots()) {
            amapContributed = amapContributed || MapTools.SOURCE_AMAP.equals(spot.source());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", spot.name());
            item.put("level", null); // 地图 POI 没有景区等级，是 null 不是「免费/全天开放」
            item.put("rating", spot.rating());
            item.put("commentCount", spot.commentCount());
            item.put("ticket", null); // 地图 POI 没有门票价；人均消费不是票价，不解析
            item.put("openTime", null);
            item.put("type", spot.type());
            item.put("address", spot.address());
            item.put("district", spot.district());
            item.put("tel", spot.tel());
            item.put("source", spot.source());
            item.put("reason", liveReason(spot));
            // 地图 API 不给评论正文，只给官方 POI 详情页入口；没有入口时前端如实说明。
            item.put("reviewUrl", spot.reviewUrl());
            item.put("reviewSource", spot.reviewSource());
            item.put("reviewViaSearch", false);
            items.add(item);
        }
        value.put("items", items);
        Fact fact =
                new Fact(
                        "builtin.inspiration:discover",
                        "CONTENT",
                        value,
                        new Evidence(
                                amapContributed ? "AMAP" : "EXTERNAL",
                                "builtin.inspiration",
                                Evidence.UNVERIFIED,
                                Instant.now(),
                                "地图 POI 实时检索快照（高德/百度），未经核验"));
        return result(context, LIVE_ADVICE, List.of(), notices, List.of(fact));
    }

    /** 推荐理由只由知识库字段拼出，缺字段就少说，绝不补形容词。 */
    private static String reasonOf(Attraction a) {
        StringBuilder sb = new StringBuilder();
        if (a.level() != null && !a.level().isBlank()) {
            sb.append(a.level());
        }
        if (a.rating() != null && !a.rating().isBlank()) {
            if (!sb.isEmpty()) {
                sb.append("，");
            }
            sb.append("评分 ").append(a.rating());
        }
        if (a.ticket() != null && !a.ticket().isBlank()) {
            if (!sb.isEmpty()) {
                sb.append("，");
            }
            sb.append("门票 ").append(a.ticket());
        }
        return sb.isEmpty() ? "知识库收录景点" : sb.toString();
    }

    /** 实时候选的理由只由区县、类别与地图真实评分拼出，缺了就少说，绝不补形容词。 */
    private static String liveReason(MapTools.ScenicSpot spot) {
        StringBuilder sb = new StringBuilder();
        if (spot.rating() != null) {
            sb.append("评分 ").append(spot.rating());
            if (spot.commentCount() != null) {
                sb.append("（").append(spot.commentCount()).append(" 条评价）");
            }
        }
        if (spot.district() != null && !spot.district().isBlank()) {
            sb.append(spot.district());
        }
        if (spot.type() != null && !spot.type().isBlank()) {
            if (!sb.isEmpty()) {
                sb.append(" · ");
            }
            sb.append(spot.type());
        }
        return sb.isEmpty() ? "地图收录 POI" : sb.toString();
    }

    private static AgentResult localInspiration(
            AgentContext context, String city, List<Attraction> found) {
        // 用户口径「好评高的放前面」：统一走 RatingOrder，评分优先、同级再看等级；
        // 大学/图书馆这类 rating 很高但不是景点的条目先剔除，博物馆/旧址等人文场馆保留。
        List<Attraction> picked = RatingOrder.ranked(found, INSPIRATION_LIMIT);
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("category", "INSPIRATION");
        value.put("city", city);
        value.put("total", found.size());
        value.put("source", "KB");
        List<Map<String, Object>> items = new ArrayList<>();
        for (Attraction a : picked) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", a.name());
            item.put("city", a.city());
            item.put("level", a.level());
            item.put("rating", a.rating());
            item.put("ticket", a.ticket());
            item.put("ticketStatus", a.ticketStatus());
            item.put("openTime", a.openTime());
            item.put("reason", reasonOf(a));
            // 知识库条目没有地图 POI id，只能给官方地图搜索页；UI 须标注「搜索页」而非评论页。
            item.put("reviewUrl", ReviewLinks.amapSearch(a.name(), a.city()));
            item.put("reviewSource", "高德地图搜索");
            item.put("reviewViaSearch", true);
            items.add(item);
        }
        value.put("items", items);
        Fact fact =
                new Fact(
                        "builtin.inspiration:picks",
                        "CONTENT",
                        value,
                        new Evidence(
                                "KB",
                                "builtin.inspiration",
                                Evidence.UNVERIFIED,
                                Instant.now(),
                                "知识库主题候选快照，票价与开放时间为原文，未逐条核验"));
        return result(context, INSPIRATION_ADVICE, List.of(), List.of(), List.of(fact));
    }
}
