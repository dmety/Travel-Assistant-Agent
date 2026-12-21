package com.travelassistant.server.service.agent.spi;

import static com.travelassistant.server.service.agent.spi.ProviderMapping.brief;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.facts;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.result;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.text;
import static com.travelassistant.server.service.agent.spi.ProviderMapping.values;

import com.travelassistant.server.domain.location.WeatherResult;
import com.travelassistant.server.service.location.LocationService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 将天气预报转换为带来源的事实，区分预报与实况。 */
final class WeatherProviderAdapter {
    private WeatherProviderAdapter() {}

    /** 信封 advice 不带温度数字与「晴/雨」断言：数字必须有 facts 出处，天气永远是预报。 */
    private static final String WEATHER_ADVICE = "已附目标城市的逐日预报，请以结构化内容为准；天气是预报不是实况，出发前请再确认。";

    static AgentResult invoke(LocationService service, AgentContext context) {
        Map<String, Object> input = values(context);
        String city = text(input.get("city"));
        if (city == null || city.isBlank()) {
            return AgentResult.refused(facts(context), List.of("city"), "查询天气需要城市名");
        }
        WeatherResult result;
        try {
            result = service.weather(city);
        } catch (RuntimeException e) {
            return new AgentResult(
                    "DEGRADED",
                    facts(context),
                    null,
                    List.of("weather"),
                    List.of("天气查询失败：" + brief(e.getMessage()) + "，未编造天气"),
                    new Usage(0L, 0));
        }
        if (result.days().isEmpty()) {
            return new AgentResult(
                    "DEGRADED",
                    facts(context),
                    null,
                    List.of("weather"),
                    List.of("高德没有返回 " + result.city() + " 的预报，未编造天气"),
                    new Usage(0L, 0));
        }
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("category", "WEATHER");
        value.put("city", result.city());
        value.put("adcode", result.adcode());
        value.put("reportTime", result.reportTime());
        value.put("source", result.source());
        value.put("queriedAt", result.queriedAt() == null ? null : result.queriedAt().toString());
        List<Map<String, Object>> days = new ArrayList<>();
        for (WeatherResult.DayWeather day : result.days()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", day.date());
            item.put("dayWeather", day.dayWeather());
            item.put("nightWeather", day.nightWeather());
            item.put("dayTemp", day.dayTemp());
            item.put("nightTemp", day.nightTemp());
            item.put("dayWind", day.dayWind());
            item.put("dayPower", day.dayPower());
            item.put("nightWind", day.nightWind());
            item.put("nightPower", day.nightPower());
            days.add(item);
        }
        value.put("days", days);
        Fact fact =
                new Fact(
                        "builtin.weather:forecast",
                        "CONTENT",
                        value,
                        new Evidence(
                                "AMAP",
                                "builtin.weather",
                                Evidence.UNVERIFIED,
                                Instant.now(),
                                "高德天气预报快照，非实况"));
        return result(
                context, WEATHER_ADVICE, List.of(), List.of("天气是预报不是实况，出行前请再确认"), List.of(fact));
    }
}
