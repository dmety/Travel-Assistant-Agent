package com.travelassistant.server.service.chat.tools;

import static com.travelassistant.server.service.chat.ChatTools.Arguments.text;

import com.fasterxml.jackson.databind.JsonNode;
import com.travelassistant.server.service.chat.ChatTools.Outcome;
import com.travelassistant.server.service.place.PlaceResolution;
import com.travelassistant.server.service.place.PlaceResolver;
import java.util.List;

public final class PlaceTool {
    private final PlaceResolver places;

    public PlaceTool(PlaceResolver places) {
        this.places = places;
    }

    public Outcome resolvePlace(JsonNode args) {
        String name = text(args, "name");
        if (name == null) {
            return new Outcome(false, "缺少 name 参数。", null);
        }
        PlaceResolution place = places.resolve(name, List.of(name));
        if (!place.resolved()) {
            String alts =
                    place.alternatives().isEmpty()
                            ? ""
                            : "；相近城市：" + String.join("、", place.alternatives());
            return new Outcome(
                    false,
                    "没认出「"
                            + name
                            + "」属于哪座城市"
                            + alts
                            + "。不要让用户重说一遍——直接把「"
                            + name
                            + "」原名传给 get_inspiration 或"
                            + " draft_itinerary，未收录的地名会自动实时检索本地景点。",
                    null);
        }
        String summary =
                "「"
                        + name
                        + "」→ "
                        + ("province".equals(place.level()) ? "省级查询范围 " : "城市 ")
                        + place.city()
                        + (place.spot() == null || place.spot().isBlank()
                                ? ""
                                : "，景点 " + place.spot())
                        + (place.note() == null || place.note().isBlank()
                                ? ""
                                : "（" + place.note() + "）");
        if ("province".equals(place.level())) {
            summary += "。这是省级查询范围，后续用该省名检索全省景点，不要替换成太原等单一城市";
        }
        if ("county".equals(place.level()) && place.city() != null) {
            // 县级地名不在按地级市建的索引里：不提示的话模型会拿地级市排程，给的景点全在别的县区
            summary += "。排「" + name + "」本地的行程时把原名传给 draft_itinerary，不要换成上级市";
        } else if ("alias".equals(place.source()) && name.equals(place.city())) {
            // 著名景区在库里没有可核验条目，按原名实时检索；别拿归属城市去查库里的同名冷门点
            summary += "。排本地行程把原名「" + name + "」传给 draft_itinerary 或 get_inspiration";
        }
        return new Outcome(true, summary, null);
    }
}
