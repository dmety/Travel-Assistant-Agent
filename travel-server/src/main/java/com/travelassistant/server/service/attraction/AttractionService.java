package com.travelassistant.server.service.attraction;

import com.travelassistant.server.domain.attraction.Attraction;
import com.travelassistant.server.repository.AttractionStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * 景点查询服务。
 *
 * <p>职责：把结果条数限制、空查询与"库不可用"的判断收敛到一处， 让控制器只负责协议转换。库不可用时抛 {@link
 * AttractionUnavailableException}，由统一异常处理转 503 并带原因， 避免把"库没加载"和"确实没有这个景点"混为一谈。
 */
@Service
public class AttractionService {

    /** 默认返回条数。 */
    public static final int DEFAULT_LIMIT = 20;

    /** 单次查询最大条数，防止一次拉全库。 */
    public static final int MAX_LIMIT = 50;

    private final AttractionStore store;

    public AttractionService(AttractionStore store) {
        this.store = store;
    }

    public Optional<List<Attraction>> curatedForCity(String city) {
        return store.curatedForCity(city);
    }

    /** 必去点在目的地内检索，不受城市推荐榜单数量限制。 */
    public List<Attraction> byNameInCity(String keyword, String city) {
        ensureAvailable();
        return store.findByNameInCity(keyword, city);
    }

    /** 按城市或省份查询。 */
    public AttractionQueryResult byCity(String city, Integer limit) {
        // 景点从只读知识库检索；库不可用时抛异常，避免误报为零条结果。
        ensureAvailable();
        int effective = normalizeLimit(limit);
        String key = city == null ? "" : city.strip();
        if (key.isEmpty()) {
            return AttractionQueryResult.empty(effective, "请提供城市名称");
        }
        List<Attraction> hit = store.findByCity(key);
        int matched = hit.size();
        if (matched == 0) {
            return AttractionQueryResult.empty(effective, "知识库中未找到城市「" + key + "」的景点");
        }
        int returned = Math.min(effective, hit.size());
        return new AttractionQueryResult(
                matched, returned, effective, null, hit.subList(0, returned));
    }

    /** 按景点名称查询（精确优先，其次名称前缀，最后名称包含）。 */
    public AttractionQueryResult byName(String keyword, Integer limit) {
        ensureAvailable();
        int effective = normalizeLimit(limit);
        String kw = keyword == null ? "" : keyword.strip();
        if (kw.isEmpty()) {
            return AttractionQueryResult.empty(effective, "请提供景点名称");
        }
        List<Attraction> hit = store.findByName(kw);
        int matched = hit.size();
        if (matched == 0) {
            return AttractionQueryResult.empty(effective, "知识库中未找到名称包含「" + kw + "」的景点");
        }
        int returned = Math.min(effective, matched);
        return new AttractionQueryResult(
                matched, returned, effective, null, hit.subList(0, returned));
    }

    /** 按 ID 查详情；库不可用时抛异常，ID 不存在返回空。 */
    public Optional<Attraction> byId(String id) {
        ensureAvailable();
        return store.findById(id);
    }

    /** 知识库状态（含不可用原因），供运维与客户端提示。 */
    public AttractionStore.Status status() {
        return store.status();
    }

    /** 城市条目：名称与收录景点数。 */
    public record CityCount(String city, int count) {}

    /** 省份分组：省名、省内总条数与按量降序的城市清单。 */
    public record ProvinceGroup(String province, int count, List<CityCount> cities) {}

    /** 全部收录城市按省份分组（知识库 tab 折叠列表的数据源）。 库不可用时与查询接口同一口径抛异常，避免前端把「没加载」误读成「没有城市」。 */
    public List<ProvinceGroup> provinces() {
        ensureAvailable();
        List<ProvinceGroup> out = new ArrayList<>();
        store.provinceCityCounts()
                .forEach(
                        (province, cities) -> {
                            List<CityCount> list = new ArrayList<>();
                            int total = 0;
                            for (var e : cities.entrySet()) {
                                list.add(new CityCount(e.getKey(), e.getValue()));
                                total += e.getValue();
                            }
                            out.add(new ProvinceGroup(province, total, list));
                        });
        return out;
    }

    /** Region aliases used to reject an external POI whose address names a different city. */
    public Map<String, Integer> knownPlaces() {
        return store.knownCities();
    }

    /** 库不可用时统一抛出，携带可读原因。 */
    private void ensureAvailable() {
        AttractionStore.Status s = store.status();
        if (!s.available()) {
            throw new AttractionUnavailableException(
                    s.reason() == null ? "景点知识库未加载，查询已停用" : s.reason());
        }
    }

    /** 限制条数：非正数取默认值，超过上限则截到上限。 */
    static int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }
}
