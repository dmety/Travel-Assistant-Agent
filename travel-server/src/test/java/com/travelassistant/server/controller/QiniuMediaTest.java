package com.travelassistant.server.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QiniuMediaTest {
    @Test
    void servesOnlyIndexedObjectsWithoutLocalMedia(@TempDir Path dir) throws Exception {
        var mapper = new ObjectMapper();
        var photo = "a".repeat(64) + ".jpg";
        Files.writeString(
                dir.resolve("spot-guides.json"),
                "{\"guides\":{\"武汉/东湖\":[{\"name\":\"磨山\",\"local\":\"" + photo + "\"}]}}");
        String base = "https://example.invalid/media/";
        var cloud = new QiniuMedia(mapper, dir.toString(), base, "test", "dummy");
        var spots = new SpotGuideController(mapper, dir.toString());
        spots.cloud = cloud;
        assertThat(spots.albums()).hasSize(1);
        assertThat(spots.image(photo).getHeaders().getLocation().toString())
                .startsWith(base + photo + "?e=");
        assertThat(spots.image("b".repeat(64) + ".jpg").getStatusCode().value()).isEqualTo(404);
        var films = new HomeFilmController(dir.toString(), mapper);
        films.cloud = cloud;
        assertThat(films.list().getBody()).hasSize(10);
        for (var film : films.list().getBody()) {
            for (String ext :
                    new String[] {".mp4", ".720.mp4", ".1080.mp4", ".jpg", ".thumb.jpg"}) {
                var result = films.media(film.file().replace(".mp4", ext));
                assertThat(result.getStatusCode().value()).isEqualTo(307);
                assertThat(result.getHeaders().getCacheControl()).contains("no-store");
                assertThat(result.getHeaders().getLocation().toASCIIString())
                        .startsWith(base)
                        .contains("&token=test:")
                        .doesNotContain("dummy");
            }
        }
        assertThat(films.media("unknown.mp4").getStatusCode().value()).isEqualTo(404);
        assertThat(films.media("../credits.json").getStatusCode().value()).isEqualTo(404);
        films.cloud = new QiniuMedia(mapper, dir.toString(), base, "", "");
        assertThat(films.list().getBody()).isEmpty();
    }
}
