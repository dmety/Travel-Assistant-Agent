package com.travelassistant.server.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

/** Public playback copies only. Raw footage and download archives stay outside this directory. */
@RestController
public class HomeFilmController {
    @Autowired(required = false)
    QiniuMedia cloud;

    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} _-]{0,99}");
    private final Path data;
    private final ObjectMapper mapper;

    public HomeFilmController(
            @Value("${travel.data-directory:./data}") String data, ObjectMapper mapper) {
        this.data = Path.of(data);
        this.mapper = mapper;
    }

    public record Film(
            String file,
            String version,
            boolean poster,
            boolean thumb,
            String source,
            Map<String, String> variants) {}

    private static final List<String> HEIGHTS = List.of("720", "1080");

    // Only accept renditions bound to an existing source. A replacement invalidates its local
    // cache.
    private Path rendition(Path root, String file, String sourceVersion) {
        if (version(root, file).isPresent()) {
            return root.resolve(file);
        }
        Path cache = data.resolve("home-renditions");
        if (root.equals(data.resolve("home-playback"))
                && Files.isDirectory(cache, LinkOption.NOFOLLOW_LINKS)) {
            return cache.resolve(sourceVersion + "-" + file);
        }
        return root.resolve(file);
    }

    private Map<String, String> variants(Path root, String stem, String sourceVersion) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String height : HEIGHTS) {
            Path path = rendition(root, stem + "." + height + ".mp4", sourceVersion);
            version(path.getParent(), path.getFileName().toString())
                    .ifPresent(value -> result.put(height, sourceVersion + "-" + value));
        }
        return result;
    }

    private Path library() {
        // The initial clone is renamed into place while the server may already be running.
        Path playback = data.resolve("home-playback");
        return Files.isDirectory(playback, LinkOption.NOFOLLOW_LINKS)
                ? playback
                : data.resolve("home-films");
    }

    private boolean exists(Path root, String name) {
        return Files.isRegularFile(root.resolve(name), LinkOption.NOFOLLOW_LINKS);
    }

    private Optional<String> version(Path root, String file) {
        try {
            var info =
                    Files.readAttributes(
                            root.resolve(file),
                            BasicFileAttributes.class,
                            LinkOption.NOFOLLOW_LINKS);
            if (info.isRegularFile() && info.size() > 0) {
                return Optional.of(info.size() + "-" + info.lastModifiedTime().toMillis());
            }
        } catch (IOException ignored) {
            // The library can change between listing a file and reading its attributes.
        }
        return Optional.empty();
    }

    @GetMapping("/api/attractions/home-films")
    public ResponseEntity<List<Film>> list() throws IOException {
        if (cloud != null && cloud.enabled()) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cloud.films());
        }
        Path root = library();
        List<Film> films = new ArrayList<>();
        if (Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            JsonNode credits =
                    exists(root, "credits.json")
                            ? mapper.readTree(root.resolve("credits.json").toFile())
                            : mapper.createObjectNode();
            try (var files = Files.list(root)) {
                for (var path : files.sorted().toList()) {
                    String file = path.getFileName().toString();
                    if (!file.endsWith(".mp4")) {
                        continue;
                    }
                    String stem = file.substring(0, file.length() - 4);
                    if (!NAME.matcher(stem).matches()) {
                        continue;
                    }
                    String id = credits.path(file).asText("");
                    String source = id.matches("m-[0-9]+") ? id : "";
                    var video = version(root, file);
                    if (video.isEmpty()) {
                        continue;
                    }
                    var poster = version(root, stem + ".jpg");
                    var thumb = version(root, stem + ".thumb.jpg");
                    films.add(
                            new Film(
                                    file,
                                    video.get() + "-" + poster.orElse("") + "-" + thumb.orElse(""),
                                    poster.isPresent(),
                                    thumb.isPresent(),
                                    source,
                                    variants(root, stem, video.get())));
                }
            }
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(films);
    }

    @GetMapping("/api/attractions/home-film")
    public ResponseEntity<FileSystemResource> media(@RequestParam String file) {
        if (cloud != null && cloud.enabled()) {
            String object = cloud.filmObject(file);
            if (object != null) return cloud.redirect(object);
            return ResponseEntity.notFound().build();
        }
        return localMedia(file);
    }

    @GetMapping(value = "/api/attractions/home-film", params = "local=true")
    public ResponseEntity<FileSystemResource> localMedia(@RequestParam String file) {
        if (cloud != null && cloud.enabled() && cloud.filmObject(file) == null) {
            return ResponseEntity.notFound().build();
        }
        Path root = library();
        String ext =
                file.endsWith(".thumb.jpg")
                        ? ".thumb.jpg"
                        : file.endsWith(".jpg") ? ".jpg" : ".mp4";
        if (!file.endsWith(ext) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            return ResponseEntity.notFound().build();
        }
        String stem = file.substring(0, file.length() - ext.length());
        int dot = stem.lastIndexOf('.');
        boolean variant =
                ext.equals(".mp4") && dot > 0 && HEIGHTS.contains(stem.substring(dot + 1));
        if (variant) {
            stem = stem.substring(0, dot);
        }
        if (!NAME.matcher(stem).matches()) {
            return ResponseEntity.notFound().build();
        }
        var original = version(root, stem + ".mp4");
        if (original.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Path path = variant ? rendition(root, file, original.get()) : root.resolve(file);
        if (version(path.getParent(), path.getFileName().toString()).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache())
                .contentType(
                        ext.equals(".mp4")
                                ? MediaType.parseMediaType("video/mp4")
                                : MediaType.IMAGE_JPEG)
                .body(new FileSystemResource(path));
    }
}
