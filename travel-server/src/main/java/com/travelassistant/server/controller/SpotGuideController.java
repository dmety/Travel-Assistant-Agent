package com.travelassistant.server.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 只读本地索引。离线采集程序原子更新索引，浏览景点不会调用外部服务。 */
@RestController
public class SpotGuideController {
    @Autowired(required = false)
    QiniuMedia cloud;

    private static final Pattern IMAGE_NAME = Pattern.compile("[a-f0-9]{64}[.](jpg|png|webp)");
    private final Path images;
    private final Index guides;
    private final Index covers;
    private final Index wikiCovers;
    private final ObjectMapper mapper;

    public SpotGuideController(
            ObjectMapper mapper, @Value("${travel.data-directory:./data}") String dir) {
        this.mapper = mapper;
        images = Path.of(dir, "spot-images");
        guides = new Index(Path.of(dir, "spot-guides.json"), "guides");
        covers = new Index(Path.of(dir, "spot-covers.json"), null);
        wikiCovers = new Index(Path.of(dir, "spot-wiki-covers.json"), null);
    }

    private final class Index {
        private final Path file;
        private final String field;
        private long modified = -1;
        private JsonNode rows = mapper.createObjectNode();

        Index(Path file, String field) {
            this.file = file;
            this.field = field;
        }

        synchronized JsonNode snapshot() {
            try {
                long timestamp = Files.getLastModifiedTime(file).toMillis();
                if (timestamp != modified) {
                    JsonNode content = mapper.readTree(file.toFile());
                    if (content != null) {
                        JsonNode next = field == null ? content : content.path(field);
                        if (next.isObject()) {
                            rows = next;
                            modified = timestamp;
                        }
                    }
                }
            } catch (IOException ignored) {
                // 未建库或更新失败时保留上一版。
            }
            return rows;
        }

        JsonNode get(String key) {
            return snapshot().path(key);
        }
    }

    public record Album(String city, String name, String cover, List<String> points) {}

    private JsonNode catalogSource;
    private List<Album> catalog = List.of();

    // 目录不传原始采集记录。仅在索引更新时核对本地照片，按原顺序保留看点名。
    @GetMapping("/api/attractions/albums")
    public synchronized List<Album> albums() {
        JsonNode source = guides.snapshot();
        if (source == catalogSource) return catalog;
        List<Album> next = new ArrayList<>();
        source.fields()
                .forEachRemaining(
                        entry -> {
                            String[] key = entry.getKey().split("/", 2);
                            if (key.length != 2 || !entry.getValue().isArray()) return;
                            List<String> points = new ArrayList<>();
                            JsonNode best = null;
                            for (JsonNode row : entry.getValue()) {
                                String name = row.path("name").asText("").strip();
                                if (name.isEmpty() || !available(row.path("local").asText("")))
                                    continue;
                                points.add(name);
                                if (best == null || coverScore(row) > coverScore(best)) best = row;
                            }
                            if (best == null) return;
                            String preview = best.path("previewLocal").asText("");
                            String cover =
                                    available(preview) ? preview : best.path("local").asText();
                            next.add(new Album(key[0], key[1], cover, List.copyOf(points)));
                        });
        catalog = List.copyOf(next);
        catalogSource = source;
        return catalog;
    }

    private static int coverScore(JsonNode row) {
        int w = row.path("width").asInt();
        int h = row.path("height").asInt();
        return Math.min(w, 1600) + (w >= h && w >= 960 ? 800 : 0);
    }

    private boolean available(String file) {
        return IMAGE_NAME.matcher(file).matches()
                && ((cloud != null && cloud.enabled() && cloud.hasImage(file))
                        || Files.isRegularFile(images.resolve(file), LinkOption.NOFOLLOW_LINKS));
    }

    @GetMapping("/api/attractions/guide")
    public Object guide(@RequestParam String city, @RequestParam String name) {
        String key = city.strip().replaceFirst("市$", "") + "/" + name.strip();
        JsonNode saved = guides.get(key);
        if (saved.isArray()) {
            // 仓库只附带少量可分发的示例图。详情与目录必须使用相同的图片可用性判断。
            List<JsonNode> points = new ArrayList<>();
            for (JsonNode row : saved) {
                if (!row.has("local")) {
                    points.add(row);
                    continue;
                }
                if (!available(row.path("local").asText(""))) continue;
                if (row.has("previewLocal") && !available(row.path("previewLocal").asText(""))) {
                    var copy = (com.fasterxml.jackson.databind.node.ObjectNode) row.deepCopy();
                    copy.remove("previewLocal");
                    points.add(copy);
                } else {
                    points.add(row);
                }
            }
            if (!points.isEmpty()) return List.copyOf(points);
        }
        JsonNode cover = covers.get(key);
        if (!cover.hasNonNull("local") || !available(cover.path("local").asText()))
            cover = wikiCovers.get(key);
        if (cover.hasNonNull("local")) return List.of(cover);
        return List.of();
    }

    @GetMapping("/api/attractions/spot-image")
    public ResponseEntity<FileSystemResource> image(@RequestParam String file) {
        if (!available(file)) return ResponseEntity.notFound().build();
        if (cloud != null && cloud.enabled() && cloud.hasImage(file)) return cloud.redirect(file);
        Path path = images.resolve(file);
        String type =
                file.endsWith(".png")
                        ? "image/png"
                        : file.endsWith(".webp") ? "image/webp" : "image/jpeg";
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(30, TimeUnit.DAYS).cachePublic().immutable())
                .contentType(MediaType.parseMediaType(type))
                .body(new FileSystemResource(path));
    }
}
