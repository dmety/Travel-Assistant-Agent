package com.travelassistant.server.controller;

import com.travelassistant.server.infrastructure.geo.CoordinateTransforms;
import com.travelassistant.server.service.map.MapTools;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 地图景点图层：{@code GET /api/map/scenic?place=黄石&limit=12}。
 *
 * <p>存在的理由：planner 的实时地图原来只画行程草案的编号点，用户看不到 「这附近有哪些景点」。对话里的 {@link MapTools#findScenicSpots} 已经有双源
 * 检索（高德 + 百度，带去重与噪音过滤），但只服务模型工具调用，页面拿不到。 本接口把同一份结果整理成图层数据，前端直接画标注。
 *
 * <p>根据底图统一为高德 GCJ-02 或百度 BD-09，显式标注 {@code coordinateSystem}。 无法换算坐标的点只保留名称等文字字段、坐标为
 * null，由前端跳过标注—— 不猜坐标系，避免把景点标到几百米外的河里。
 */
@RestController
public class ScenicMapController {

    /** 与 {@link MapTools} 的硬顶一致；这里只做入口校验，真正的夹取在工具层。 */
    private static final int MAX_LIMIT = 12;

    private final MapTools maps;

    public ScenicMapController(MapTools maps) {
        this.maps = maps;
    }

    @GetMapping("/api/map/scenic")
    public ResponseEntity<Object> scenic(
            @RequestParam(required = false) String place,
            @RequestParam(defaultValue = "12") int limit,
            @RequestParam(defaultValue = "BD-09") String crs) {
        if (!"BD-09".equals(crs) && !"GCJ-02".equals(crs)) {
            return ResponseEntity.badRequest().body(Map.of("error", "不支持的地图坐标系"));
        }
        String name = place == null ? "" : place.strip();
        if (name.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "请提供地名：place"));
        }
        MapTools.ScenicResult result =
                maps.findScenicSpots(name, Math.min(Math.max(limit, 1), MAX_LIMIT));
        // 双源同名景点坐标差常在两三百米（超过 MapTools 的 50 米去重阈值），
        // 直接下发会在同一处叠两个钉。图层按名称去重、保留排名靠前的那条。
        Map<String, Map<String, Object>> unique = new LinkedHashMap<>();
        int withoutCoordinates = 0;
        for (MapTools.ScenicSpot spot : result.spots()) {
            String key = spot.name() == null ? "" : spot.name().strip();
            if (unique.containsKey(key)) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", spot.name());
            item.put("type", spot.type());
            item.put("address", spot.address());
            item.put("rating", spot.rating());
            item.put("commentCount", spot.commentCount());
            item.put("source", spot.source());
            var point =
                    spot.lat() == null || spot.lon() == null
                            ? null
                            : CoordinateTransforms.toGcj02(
                                    spot.lat(), spot.lon(), spot.coordinateSystem());
            if (point == null) {
                withoutCoordinates++;
                item.put("lat", null);
                item.put("lon", null);
            } else {
                if ("BD-09".equals(crs)) {
                    point = CoordinateTransforms.gcj02ToBd09(point.lat(), point.lon());
                }
                item.put("lat", point.lat());
                item.put("lon", point.lon());
            }
            unique.put(key, item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("place", result.place());
        body.put("coordinateSystem", crs);
        body.put("items", new ArrayList<>(unique.values()));
        body.put("notices", result.notices());
        if (withoutCoordinates > 0) {
            body.put("skippedWithoutCoordinates", withoutCoordinates);
        }
        return ResponseEntity.ok(body);
    }
}
