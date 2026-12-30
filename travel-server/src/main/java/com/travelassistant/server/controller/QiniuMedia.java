package com.travelassistant.server.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;

/** Only indexed travel media can be redirected to the private bucket. */
@Component
final class QiniuMedia {
    private final String base;
    private final String access;
    private final String secret;
    private final Set<String> images = new HashSet<>();
    private final List<HomeFilmController.Film> films = new ArrayList<>();
    private final Map<String, String> objects = new HashMap<>();

    QiniuMedia(
            ObjectMapper mapper,
            @Value("${travel.data-directory:./data}") String dir,
            @Value("${QINIU_MEDIA_BASE:http://tqsotnwf2.hn-bkt.clouddn.com/media/}") String base,
            @Value("${QINIU_ACCESS_KEY:}") String access,
            @Value("${QINIU_SECRET_KEY:}") String secret)
            throws IOException {
        this.base = base.endsWith("/") ? base : base + "/";
        this.access = access;
        this.secret = secret;
        if (!enabled()) return;
        URI uri = URI.create(this.base);
        if (uri.getHost() == null
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null
                || !Set.of("https", "http").contains(uri.getScheme())) {
            throw new IllegalArgumentException("Invalid QINIU_MEDIA_BASE");
        }
        for (String index :
                List.of("spot-guides.json", "spot-covers.json", "spot-wiki-covers.json")) {
            Path path = Path.of(dir, index);
            if (!Files.isRegularFile(path)) continue;
            var rows = mapper.readTree(path.toFile());
            if (index.equals("spot-guides.json")) rows = rows.path("guides");
            for (var group : rows) {
                for (var row : group.isArray() ? group : List.of(group)) {
                    for (String field : List.of("local", "previewLocal")) {
                        String file = row.path(field).asText("");
                        if (!file.isEmpty()) images.add(file);
                    }
                }
            }
        }
        // These are the object keys of the uploaded renditions, independent of local mtimes.
        add("01-贡嘎雪山", "m-000125964444551745536", "32617703-1798528472084");
        add("02-贡嘎冰川", "m-000125964444551745536", "33579183-1798528472122");
        add("03-印尼火山", "m-000125964501267124224", "33007230-1798528472158");
        add("04-印尼森林", "m-000181449605921509376", "21186596-1798528472181");
        add("05-乌鲁瓦图海岸", "m-000125964500260491264", "21776066-1798528472204");
        add("06-婆罗摩火山", "m-000181449605942480896", "28411869-1798528472232");
        add("07-肇兴侗寨", "m-000125964536876765184", "28021660-1798528472264");
        add("08-赛武瀑布", "m-000181449606026366976", "33045037-1798528472300");
        add("09-阿西里西大草原", "m-000125964530098769920", "25444121-1798528472328");
        add("10-城市暮色", "m-000125964456564232192", "36406337-1798528472366");
    }

    private void add(String stem, String source, String version) {
        for (String suffix : List.of(".mp4", ".jpg", ".thumb.jpg")) {
            objects.put(stem + suffix, stem + suffix);
        }
        for (String suffix : List.of(".720.mp4", ".1080.mp4")) {
            objects.put(stem + suffix, version + "-" + stem + suffix);
        }
        films.add(
                new HomeFilmController.Film(
                        stem + ".mp4",
                        version,
                        true,
                        true,
                        source,
                        Map.of("720", version, "1080", version)));
    }

    boolean enabled() {
        return !access.isBlank() && !secret.isBlank();
    }

    boolean hasImage(String file) {
        return images.contains(file);
    }

    String filmObject(String file) {
        return objects.get(file);
    }

    List<HomeFilmController.Film> films() {
        return List.copyOf(films);
    }

    ResponseEntity<FileSystemResource> redirect(String object) {
        String url =
                base
                        + UriUtils.encodePathSegment(object, StandardCharsets.UTF_8)
                        + "?e="
                        + Instant.now().plusSeconds(1800).getEpochSecond();
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            String signature =
                    Base64.getUrlEncoder()
                            .encodeToString(mac.doFinal(url.getBytes(StandardCharsets.UTF_8)));
            return ResponseEntity.status(307)
                    .cacheControl(CacheControl.noStore())
                    .header("Referrer-Policy", "no-referrer")
                    .location(URI.create(url + "&token=" + access + ":" + signature))
                    .build();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Qiniu signing unavailable", ex);
        }
    }
}
