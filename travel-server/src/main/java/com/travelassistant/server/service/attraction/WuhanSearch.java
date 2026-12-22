package com.travelassistant.server.service.attraction;

import com.fasterxml.jackson.databind.*;
import com.travelassistant.server.domain.attraction.Attraction;
import jakarta.annotation.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class WuhanSearch {
    private final AttractionService facts;
    private final boolean enabled;
    private final Path dir;
    private final SortedMap<String, String> docs = new TreeMap<>();
    private final Map<String, JsonNode> evidence = new HashMap<>();
    private final ScheduledExecutorService worker =
            Executors.newSingleThreadScheduledExecutor(
                    Thread.ofPlatform().daemon().name("wuhan-embedding").factory());
    private final Semaphore slot = new Semaphore(1);
    private volatile boolean ready;
    private WuhanVectors vectors;

    public WuhanSearch(
            AttractionService facts,
            @Value("${semantic.enabled:false}") boolean enabled,
            @Value("${semantic.model-dir:${SEMANTIC_MODEL_DIR:./semantic}}") String dir) {
        this.facts = facts;
        this.enabled = enabled;
        this.dir = Path.of(dir);
    }

    @PostConstruct
    void start() {
        for (var a : facts.curatedForCity("武汉").orElse(List.of())) {
            if (wuhan(a))
                docs.put(
                        a.id(),
                        a.name()
                                + "｜"
                                + Objects.toString(a.type(), "")
                                + "｜"
                                + Objects.toString(a.description(), ""));
        }
        if (docs.isEmpty()) return;
        try {
            var file = Path.of(facts.status().path()).resolveSibling("attractions/湖北省.json");
            for (var row : new ObjectMapper().readTree(file.toFile()).required("records")) {
                String id = row.path("id").asText();
                if (docs.containsKey(id)) evidence.put(id, row);
            }
        } catch (Exception ex) {
            LoggerFactory.getLogger(getClass()).warn("武汉字段证据不可用");
        }
        if (enabled) worker.execute(this::prepare);
    }

    private static boolean wuhan(Attraction a) {
        return "湖北省".equals(a.province()) && ("武汉".equals(a.city()) || "武汉市".equals(a.city()));
    }

    private void prepare() {
        long start = System.nanoTime();
        try {
            if (vectors == null) vectors = new WuhanVectors(dir);
            vectors.sync(docs);
            ready = true;
            LoggerFactory.getLogger(getClass())
                    .info(
                            "武汉向量就绪 count={} ms={}",
                            docs.size(),
                            (System.nanoTime() - start) / 1000000);
        } catch (Exception | LinkageError ex) {
            LoggerFactory.getLogger(getClass()).warn("武汉向量降级 {}", ex.getClass().getSimpleName());
            if (!worker.isShutdown()) worker.schedule(this::prepare, 60, TimeUnit.SECONDS);
        }
    }

    private List<String> vectorIds(String q) {
        if (!ready || !slot.tryAcquire()) return List.of();
        try {
            var task =
                    worker.submit(
                            () -> {
                                try {
                                    return vectors.search(q);
                                } catch (Exception | LinkageError e) {
                                    ready = false;
                                    worker.schedule(this::prepare, 15, TimeUnit.SECONDS);
                                    return List.<String>of();
                                } finally {
                                    slot.release();
                                }
                            });
            return task.get(800, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException | RejectedExecutionException ignored) {
        }
        return List.of();
    }

    static void merge(Map<String, Double> scores, List<String> ids) {
        int rank = 0;
        for (String id : new LinkedHashSet<>(ids)) {
            scores.merge(id, 1.0 / (60 + ++rank), Double::sum);
            if (rank == 30) break;
        }
    }

    private static Set<String> terms(String q) {
        Set<String> grams = new HashSet<>();
        // 仅扩展召回词，不能据此断言距离或开放状态。
        if (q.contains("江边") || q.contains("江景")) grams.addAll(List.of("江滩", "沿江", "观江", "江岸"));
        if (q.contains("湖边") || q.contains("湖景")) grams.addAll(List.of("环湖", "湖畔", "湖岸", "滨湖"));
        if (q.contains("散步")) grams.addAll(List.of("步道", "绿道", "漫步"));
        for (String word : q.split("[^\\p{L}\\p{N}]+")) {
            for (int i = 1; i < word.length(); i++) grams.add(word.substring(i - 1, i + 1));
            if (word.length() == 1) grams.add(word);
        }
        return grams;
    }

    private List<String> keywords(String q) {
        var grams = terms(q);
        Map<String, Integer> scores = new TreeMap<>();
        docs.forEach(
                (id, text) -> {
                    int n = 0;
                    String name = text.substring(0, text.indexOf('｜'));
                    for (String gram : grams)
                        if (text.contains(gram)) n += name.contains(gram) ? 2 : 1;
                    if (n > 0) scores.put(id, n);
                });
        return scores.keySet().stream()
                .sorted(Comparator.comparingInt(scores::get).reversed())
                .limit(30)
                .toList();
    }

    // Nearest neighbours alone cannot establish that an activity exists at a site.
    private static final List<List<String>> CONCEPTS =
            List.of(
                    List.of("江边", "江景", "江滩", "沿江", "观江", "江岸"),
                    List.of("湖边", "湖景", "环湖", "湖畔", "湖岸", "滨湖", "绿道"),
                    List.of("散步", "步道", "绿道", "漫步", "步行", "栈道"),
                    List.of("铁路", "铁道", "火车"),
                    List.of("海关", "江汉关"),
                    List.of("早点", "过早", "小吃"),
                    List.of("矿物", "矿石", "岩石"),
                    List.of("科普", "科学技术", "科技馆"),
                    List.of("游乐", "主题公园", "游乐园"),
                    List.of("动物", "企鹅", "海豚", "极地", "熊猫"),
                    List.of("寺院", "禅寺", "佛教", "寺庙"),
                    List.of("工业", "厂房", "工厂", "旧址改造"),
                    List.of("爬山", "登山", "山峰", "山风景区"));

    private static java.util.function.Predicate<String> evidenceFilter(String query, String raw) {
        String core =
                query.replaceAll(
                        "自然风光|需要|风景优美|武汉市?|想要|想去|想找|想看|想吃|想了解|寻找|观看|观赏|欣赏|体验|了解|认识|参观|打卡|适合|哪里|推荐|地方|可以|有没有|带孩子|小朋友|带娃|免费|门票|不超过|以内|[0-9.]+元|的|想|去|看",
                        " ");
        Set<String> grams = new HashSet<>();
        for (String word : core.split("[^\\p{L}]+")) {
            for (int i = 1; i < word.length(); i++) grams.add(word.substring(i - 1, i + 1));
        }
        if (grams.isEmpty()) return text -> false;
        var concepts =
                CONCEPTS.stream().filter(group -> group.stream().anyMatch(core::contains)).toList();
        // Keep concrete requirements even if the model shortened its preference argument.
        var details =
                REQUIRED_DETAIL
                        .matcher(query + " " + Objects.toString(raw, ""))
                        .results()
                        .map(java.util.regex.MatchResult::group)
                        .distinct()
                        .toList();
        return text -> {
            if (!details.stream().allMatch(text::contains)) return false;
            long matches = grams.stream().filter(text::contains).count();
            // Count a related concept as two overlapping character pairs at most.
            if (concepts.stream().anyMatch(group -> group.stream().anyMatch(text::contains)))
                matches = Math.max(matches, 2);
            return matches * 3 >= grams.size();
        };
    }

    private static final java.util.regex.Pattern REQUIRED_DETAIL =
            java.util.regex.Pattern.compile(
                    "野生|捕食|放养|潜水|冲浪|滑雪|攀冰|蹦极|跳伞|漂流|露营|骑马|温泉|火山|熔岩|珊瑚|极光|冰川|海滩|海边|沙漠|雪山|鲸鱼|北极熊|企鹅|熊猫|恐龙|无障碍");
    private static final java.util.regex.Pattern PRICE =
            java.util.regex.Pattern.compile(
                    "^(?:政府定价门票|门票|全价票|成人票|全日票|入园票：全价票)?([0-9]+(?:[.][0-9]+)?)元");

    static boolean withinBudget(String ticket, double ceiling) {
        if (!Double.isFinite(ceiling) || ceiling < 0) return false;
        var price = PRICE.matcher(ticket);
        if (price.find()) return Double.parseDouble(price.group(1)) <= ceiling;
        // A free perimeter or concession is not proof of free admission.
        return ticket.matches(
                "^(?:免费|公园主体免费|公共区域免费|公共游览区域免费|常设参观免费|基本参观免费|观桥免费|本馆面向全社会免费|对民众免费开放).*");
    }

    private void field(
            Map<String, Object> row,
            JsonNode source,
            String key,
            String label,
            String value,
            boolean verified) {
        if (verified
                && value != null
                && source != null
                && value.equals(source.path(key).asText().strip())
                && !source.path(key + "_source").asText().isBlank()
                && !source.path(key + "_checked_at").asText().isBlank()) {
            row.put(label, value);
            row.put(label + "Source", source.path(key + "_source").asText());
            row.put(label + "CheckedAt", source.path(key + "_checked_at").asText());
        } else row.put(label, "待确认");
    }

    public record Result(String mode, List<Map<String, Object>> rows, boolean pending) {
        public String summary() {
            StringBuilder out =
                    new StringBuilder(mode)
                            .append(pending ? "，仅供待确认，不能保证满足票价、时间或其他限制" : "，仅按偏好相关性排序");
            if (rows.isEmpty()) out.append("，没有可靠候选。现有资料无法证实该需求，请更换条件。");
            for (var r : rows) {
                out.append("\n")
                        .append(r.get("name"))
                        .append(" [")
                        .append(r.get("id"))
                        .append("] ");
                for (String k : List.of("description", "ticket", "openTime")) {
                    out.append(
                                    switch (k) {
                                        case "ticket" -> " 门票 ";
                                        case "openTime" -> " 开放 ";
                                        default -> "";
                                    })
                            .append(r.get(k));
                    if (r.containsKey(k + "Source"))
                        out.append("（")
                                .append(r.get(k + "CheckedAt"))
                                .append(" ")
                                .append(r.get(k + "Source"))
                                .append("）");
                }
            }
            return out.toString();
        }
    }

    boolean ready() {
        return ready;
    }

    public Result search(String city, String query, int limit, boolean pending, Double maxTicket) {
        return search(city, query, limit, pending, maxTicket, null, null);
    }

    public Result search(
            String city,
            String query,
            int limit,
            boolean pending,
            Double maxTicket,
            String visitAt,
            String raw) {
        pending |= maxTicket != null || visitAt != null;
        if (!("武汉".equals(city) || "武汉市".equals(city))
                || query == null
                || query.isBlank()
                || query.length() > 256) return new Result("仅支持武汉短偏好", List.of(), true);
        var supports = evidenceFilter(query, raw);
        var ids = vectorIds(query);
        Map<String, Double> scores = new LinkedHashMap<>();
        merge(scores, ids);
        merge(scores, keywords(query));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String id :
                scores.keySet().stream()
                        .sorted(Comparator.comparingDouble(scores::get).reversed())
                        .toList()) {
            if (!docs.containsKey(id)) continue;
            var a = facts.byId(id).filter(WuhanSearch::wuhan).orElse(null);
            if (a == null) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", id);
            row.put("name", a.name());
            row.put("city", a.city());
            row.put("source", a.sourceText());
            var source = evidence.get(id);
            field(row, source, "description", "description", a.description(), true);
            String proof =
                    a.name() + " " + (row.containsKey("descriptionSource") ? a.description() : "");
            if (!supports.test(proof)) continue;
            field(row, source, "ticket", "ticket", a.ticket(), "verified".equals(a.ticketStatus()));
            if (maxTicket != null && !withinBudget(row.get("ticket").toString(), maxTicket))
                continue;
            field(
                    row,
                    source,
                    "open_time",
                    "openTime",
                    a.openTime(),
                    "verified".equals(a.openTimeStatus()));
            if (visitAt != null && outsideHours(row.get("openTime").toString(), visitAt)) continue;
            row.put("pending", pending);
            rows.add(row);
            if (rows.size() >= Math.clamp(limit, 1, 20)) break;
        }
        return new Result(ids.isEmpty() ? "武汉关键词检索（向量降级）" : "武汉混合检索", rows, pending);
    }

    static boolean outsideHours(String hours, String visitAt) {
        var date = java.util.regex.Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}").matcher(visitAt);
        if (date.find()) {
            try {
                int day = java.time.LocalDate.parse(date.group()).getDayOfWeek().getValue();
                String weekday = "周" + "一二三四五六日".charAt(day - 1);
                if (hours.matches(".*" + weekday + "\\s*(全天)?(闭馆|关闭|休馆|不开放).*")) return true;
                var days =
                        java.util.regex.Pattern.compile("周([一二三四五六日])至周([一二三四五六日])").matcher(hours);
                if (days.find() && hours.indexOf("至周") == hours.lastIndexOf("至周")) {
                    int start = " 一二三四五六日".indexOf(days.group(1));
                    int end = " 一二三四五六日".indexOf(days.group(2));
                    if (start <= end && (day < start || day > end)) return true;
                }
            } catch (java.time.DateTimeException invalid) {
                return true;
            }
        }
        var time =
                java.util.regex.Pattern.compile("(?<![0-9])([01]?[0-9]|2[0-3]):([0-5][0-9])")
                        .matcher(visitAt);
        if (!time.find()) return false;
        int minute = Integer.parseInt(time.group(1)) * 60 + Integer.parseInt(time.group(2));
        var range =
                java.util.regex.Pattern.compile(
                                "([0-9]{1,2}):([0-9]{2})\\s*[-至—]\\s*([0-9]{1,2}):([0-9]{2})")
                        .matcher(hours);
        boolean found = false;
        while (range.find()) {
            found = true;
            int from = Integer.parseInt(range.group(1)) * 60 + Integer.parseInt(range.group(2));
            int to = Integer.parseInt(range.group(3)) * 60 + Integer.parseInt(range.group(4));
            if (from < to ? minute >= from && minute < to : minute >= from || minute < to)
                return false;
        }
        return found;
    }

    @PreDestroy
    void stop() {
        ready = false;
        worker.execute(
                () -> {
                    try {
                        if (vectors != null) vectors.close();
                    } catch (Exception ignored) {
                    }
                });
        worker.shutdown();
    }
}
