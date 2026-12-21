package com.travelassistant.server.service.chat.tools;

import static com.travelassistant.server.service.chat.ChatTools.Arguments.text;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.envelopeOutcome;
import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.foodHighlight;

import com.fasterxml.jackson.databind.JsonNode;
import com.travelassistant.server.domain.attraction.Attraction;
import com.travelassistant.server.repository.AttractionStore;
import com.travelassistant.server.service.agent.orchestration.AgentOrchestrator;
import com.travelassistant.server.service.agent.orchestration.DispatchOutcome;
import com.travelassistant.server.service.agent.orchestration.DispatchRequest;
import com.travelassistant.server.service.chat.ChatTools.Outcome;
import com.travelassistant.server.service.map.MapTools;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class FoodTool {
    private final AttractionStore store;
    private final MapTools maps;
    private final AgentOrchestrator orchestrator;

    public FoodTool(AttractionStore store, MapTools maps, AgentOrchestrator orchestrator) {
        this.store = store;
        this.maps = maps;
        this.orchestrator = orchestrator;
    }

    public Outcome food(JsonNode args) {
        String city = text(args, "city");
        if (city == null) {
            return new Outcome(false, "缺少 city 参数。", null);
        }
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("city", city);
        boolean geocodedReference = false;
        // 锚点口径必须与「美食」视图一致：优先知识库真实景点坐标（城市键→景点名），
        // 城市名地理编码只在前两者都没有时兜底。城市中心常落在行政点，周边未必有游客
        // 餐馆；景点坐标才有稳定召回（例：武当山→十堰的风景区坐标）。
        String anchorId = anchorOf(city);
        if (anchorId == null) {
            Optional<Attraction> byName = anchorByName(city);
            if (byName.isPresent()) {
                Attraction a = byName.get();
                anchorId = a.id();
                if (a.city() != null && !a.city().isBlank()) {
                    context.put("city", a.city());
                }
            }
        }
        if (anchorId != null) {
            context.put("attractionIds", List.of(anchorId));
        } else {
            try {
                MapTools.GeoAnchor anchor = maps.geocodeAnchor(city, city);
                Map<String, Object> reference = new LinkedHashMap<>();
                reference.put("lat", anchor.lat());
                reference.put("lon", anchor.lon());
                reference.put("coordinateSystem", anchor.coordinateSystem());
                reference.put("source", "AMAP_GEOCODE");
                reference.put("referenceName", anchor.placeName());
                context.put("anchor", reference);
                geocodedReference = true;
            } catch (RuntimeException ignored) {
                return new Outcome(
                        false,
                        "「" + city + "」没有可用的景点坐标，地图也未能将城市名解析为搜索参考点；" + "本轮未检索餐馆，不编造店名。",
                        null);
            }
        }
        DispatchOutcome outcome =
                orchestrator.dispatch(new DispatchRequest("FOOD_RECOMMEND", context, Map.of()));
        Outcome result =
                envelopeOutcome(orchestrator, outcome, "FOOD_RECOMMEND", foodHighlight(outcome));
        // 工具只交代数据口径，不塞「怎么组织回答」的指令：那类说明由系统提示统一说一次。
        // 菜名清单来自通用资料、距离基准只在地理编码兜底时出现：两项都按本次实际字段状态上报 code。
        List<String> codes = new ArrayList<>();
        if (result.ok()) {
            codes.add("GENERAL_DISH_LIST");
        }
        if (geocodedReference) {
            codes.add("GEOCODE_REFERENCE");
        }
        Outcome tagged = result.plusDisclaimers(codes);
        if (!result.ok() || !geocodedReference) {
            return tagged;
        }
        return new Outcome(
                tagged.ok(),
                tagged.summary() + "；距离以高德对「" + city + "」地理编码得到的搜索参考点为起点。",
                tagged.card(),
                tagged.disclaimers());
    }

    /** 取该城市第一个带坐标系的景点当锚点；没有就不查，绝不按城市中心兜底。 */
    private String anchorOf(String city) {
        for (Attraction a : store.findByCity(city)) {
            if (hasAnchor(a)) {
                return a.id();
            }
        }
        return null;
    }

    /** 名称兜底：用户说「武当山」而库里城市键是「十堰」时，用同名景点的真实坐标。 */
    private Optional<Attraction> anchorByName(String name) {
        for (Attraction a : store.findByName(name)) {
            if (hasAnchor(a)) {
                return Optional.of(a);
            }
        }
        return Optional.empty();
    }

    private static boolean hasAnchor(Attraction a) {
        return a != null
                && a.lat() != null
                && a.lon() != null
                && a.coordinateSystem() != null
                && !a.coordinateSystem().isBlank();
    }
}
