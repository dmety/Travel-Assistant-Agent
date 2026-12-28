package com.travelassistant.server.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.infrastructure.amap.AmapClient;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Authenticated image proxy. Provider credentials and error bodies never reach the terminal. */
@RestController
public class CliMapController {
    private final AmapClient amap;
    private final RestTemplate http;
    private final String key;
    private final ObjectMapper json;

    public CliMapController(
            AmapClient amap,
            RestTemplateBuilder builder,
            ObjectMapper json,
            @Value("${travel.amap.key:}") String key) {
        this.amap = amap;
        this.key = key;
        this.json = json;
        this.http =
                builder.connectTimeout(Duration.ofSeconds(5))
                        .readTimeout(Duration.ofSeconds(8))
                        .build();
    }

    public record Request(
            String city,
            List<String> names,
            String mode,
            Integer zoom,
            Double lon,
            Double lat,
            Integer width,
            Integer height) {
        public Request(
                String city,
                List<String> names,
                String mode,
                Integer zoom,
                Double lon,
                Double lat) {
            this(city, names, mode, zoom, lon, lat, null, null);
        }
    }

    public record Point(String name, double lon, double lat) {}

    /** 网页只请求底图，不随每次平移重复地理编码、路线规划。 */
    @GetMapping("/api/map/base")
    public ResponseEntity<byte[]> base(
            @RequestParam double lon,
            @RequestParam double lat,
            @RequestParam int zoom,
            @RequestParam int width,
            @RequestParam int height) {
        if (!Double.isFinite(lon)
                || !Double.isFinite(lat)
                || Math.abs(lon) > 180
                || Math.abs(lat) > 85
                || zoom < 3
                || zoom > 16
                || width < 64
                || width > 1024
                || height < 64
                || height > 1024) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "地图中心、级别或尺寸无效");
        }
        if (key == null || key.isBlank()) throw unavailable("未配置高德地图");
        String url =
                String.format(
                        Locale.ROOT,
                        "https://restapi.amap.com/v3/staticmap?location=%.6f,%.6f&zoom=%d&size=%d*%d&scale=2&key=%s",
                        lon,
                        lat,
                        zoom,
                        width,
                        height,
                        enc(key));
        try {
            byte[] png = http.getForObject(URI.create(url), byte[].class);
            if (png != null && png.length >= 24 && png.length <= 8_000_000) {
                var header = java.nio.ByteBuffer.wrap(png);
                if (header.getLong() == 0x89504e470d0a1a0aL
                        && header.getInt(16) == width * 2
                        && header.getInt(20) == height * 2) {
                    return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(png);
                }
            }
        } catch (org.springframework.web.client.RestClientException ignored) {
            // 上游异常消息可能包含带 key 的完整 URL。
        }
        throw unavailable("高德底图暂不可用，请稍后重试");
    }

    @PostMapping("/api/location/cli-map")
    public Map<String, Object> render(@RequestBody Request request) {
        validateRequest(request);
        try {
            List<Point> points = new ArrayList<>();
            for (String name : request.names()) {
                String[] xy = amap.geocode(name, request.city()).split(",");
                points.add(new Point(name, Double.parseDouble(xy[0]), Double.parseDouble(xy[1])));
            }
            boolean routed = request.mode() != null && !request.mode().equals("OVERVIEW");
            if (routed && points.size() > 5) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "实际路线每次最多5个地点，请按天查看");
            }
            StringJoiner markers = new StringJoiner("|");
            for (int i = 0; i < points.size(); i++) {
                markers.add("mid,0xD94B35," + (char) ('A' + i) + ":" + xy(points.get(i)));
            }
            StringJoiner paths = routePaths(request, points, routed);
            int width = request.width() == null ? 1280 : request.width(),
                    height = request.height() == null ? 720 : request.height();
            if (width < 240 || width > 2048 || height < 120 || height > 1536) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "地图尺寸超出范围");
            }
            String url =
                    "https://restapi.amap.com/v3/staticmap?key="
                            + enc(key)
                            + "&size="
                            + ((width + 1) / 2)
                            + "*"
                            + ((height + 1) / 2)
                            + "&scale=2&markers="
                            + enc(markers.toString());
            if (paths.length() > 0) {
                url += "&paths=" + enc(paths.toString());
            }
            if (request.zoom() != null) {
                if (request.zoom() < 3 || request.zoom() > 17) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "地图级别须为3至17");
                }
                url += "&zoom=" + request.zoom();
            }
            if (request.lon() != null && request.lat() != null) {
                if (!Double.isFinite(request.lon())
                        || !Double.isFinite(request.lat())
                        || Math.abs(request.lon()) > 180
                        || Math.abs(request.lat()) > 85) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "地图中心坐标无效");
                }
                url +=
                        "&location="
                                + String.format(
                                        Locale.ROOT, "%.6f,%.6f", request.lon(), request.lat());
            }
            byte[] bytes = http.getForObject(URI.create(url), byte[].class);
            if (bytes == null
                    || bytes.length > 4_000_000
                    || javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(bytes))
                            == null) {
                throw unavailable("地图图片未返回；请检查静态地图服务权限或配额");
            }
            return Map.of(
                    "image",
                    Base64.getEncoder().encodeToString(bytes),
                    "points",
                    points,
                    "source",
                    "高德地图",
                    "coordinateSystem",
                    "GCJ-02",
                    "queriedAt",
                    Instant.now().toString(),
                    "notice",
                    routed ? "道路规划路径，非实时定位导航；端点须核对，打车价格另查" : "游览顺序示意连线，不代表沿道路导航路径");
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw unavailable("地图生成失败，请核对地点、网络和地图服务权限；未生成替代地图");
        }
    }

    private static String xy(Point p) {
        return String.format(Locale.ROOT, "%.6f,%.6f", p.lon(), p.lat());
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static ResponseStatusException unavailable(String reason) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, reason);
    }

    private StringJoiner routePaths(Request request, List<Point> points, boolean routed)
            throws Exception {
        StringJoiner paths = new StringJoiner("|");
        if (routed) {
            for (int i = 1; i < points.size(); i++) {
                String mode = request.mode().equals("WALKING") ? "walking" : "driving";
                String url =
                        "https://restapi.amap.com/v3/direction/"
                                + mode
                                + "?key="
                                + enc(key)
                                + "&origin="
                                + xy(points.get(i - 1))
                                + "&destination="
                                + xy(points.get(i))
                                + "&extensions=all";
                JsonNode response = json.readTree(http.getForObject(URI.create(url), String.class));
                if (!"1".equals(response.path("status").asText())
                        || response.path("route").path("paths").isEmpty()) {
                    throw unavailable("实际路线未返回，请切换顺序示意或核对端点");
                }
                List<String> coords = new ArrayList<>();
                for (JsonNode step : response.path("route").path("paths").get(0).path("steps")) {
                    for (String coord : step.path("polyline").asText().split(";")) {
                        if (coord.matches("[0-9.]+,[0-9.]+")) {
                            coords.add(coord);
                        }
                    }
                }
                if (coords.size() < 2) {
                    throw unavailable("实际路线缺少道路几何，不能使用直线冒充导航");
                }
                List<String> sampled = new ArrayList<>();
                for (int k = 0; k < coords.size(); k += Math.max(1, (coords.size() + 59) / 60)) {
                    sampled.add(coords.get(k));
                }
                sampled.add(coords.get(coords.size() - 1));
                paths.add("4,0x286FE8,0.9,,:" + String.join(";", sampled));
            }
        } else if (points.size() > 1) {
            paths.add(
                    "3,0xD94B35,0.7,,:"
                            + String.join(";", points.stream().map(CliMapController::xy).toList()));
        }

        return paths;
    }

    private void validateRequest(Request request) {
        if (request.names() == null
                || request.names().isEmpty()
                || request.names().size() > 10
                || request.names().stream()
                        .anyMatch(n -> n == null || n.isBlank() || n.length() > 100)
                || request.city() == null
                || request.city().isBlank()
                || request.city().length() > 80) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供城市和1至10个明确地点");
        }
        if (!Set.of("OVERVIEW", "DRIVING", "WALKING")
                .contains(request.mode() == null ? "OVERVIEW" : request.mode())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "地图模式须为 OVERVIEW、DRIVING 或 WALKING");
        }
        if (request.zoom() != null && (request.zoom() < 3 || request.zoom() > 17)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "地图级别须为3至17");
        }
        if ((request.lon() == null) != (request.lat() == null)
                || request.lon() != null
                        && (!Double.isFinite(request.lon())
                                || !Double.isFinite(request.lat())
                                || Math.abs(request.lon()) > 180
                                || Math.abs(request.lat()) > 85)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "地图中心坐标无效");
        }
        if (key == null || key.isBlank()) {
            throw unavailable("未配置地图服务，无法生成真实底图");
        }
    }
}
