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
            @Value("${semantic.model-dir:${LOCALAPPDATA:.}/TravelAssistant/semantic}") String dir) {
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

    private List<String> keywords(String q) {
        Set<String> grams = new HashSet<>();
        // 仅扩展召回词，不能据此断言距离或开放状态。
        if (q.contains("江边") || q.contains("江景")) grams.addAll(List.of("江滩", "沿江", "观江", "江岸"));
        if (q.contains("湖边") || q.contains("湖景")) grams.addAll(List.of("环湖", "湖畔", "湖岸", "滨湖"));
        if (q.contains("散步")) grams.addAll(List.of("步道", "绿道", "漫步"));
        for (String word : q.split("[^\\p{L}\\p{N}]+")) {
            for (int i = 1; i < word.length(); i++) grams.add(word.substring(i - 1, i + 1));
            if (word.length() == 1) grams.add(word);
        }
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
            if (rows.isEmpty()) out.append("，没有可靠候选");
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
        pending |= maxTicket != null;
        if (!("武汉".equals(city) || "武汉市".equals(city))
                || query == null
                || query.isBlank()
                || query.length() > 256) return new Result("仅支持武汉短偏好", List.of(), true);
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
            field(row, source, "ticket", "ticket", a.ticket(), "verified".equals(a.ticketStatus()));
            if (maxTicket != null) {
                var price =
                        java.util.regex.Pattern.compile(
                                        "^(?:政府定价门票|门票|全价票|成人票|入园票：全价票)?([0-9]+(?:[.][0-9]+)?)元")
                                .matcher(row.get("ticket").toString());
                if (price.find() && Double.parseDouble(price.group(1)) > maxTicket) continue;
            }
            field(
                    row,
                    source,
                    "open_time",
                    "openTime",
                    a.openTime(),
                    "verified".equals(a.openTimeStatus()));
            row.put("pending", pending);
            rows.add(row);
            if (rows.size() >= Math.clamp(limit, 1, 20)) break;
        }
        return new Result(ids.isEmpty() ? "武汉关键词检索（向量降级）" : "武汉混合检索", rows, pending);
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
