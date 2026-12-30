package com.travelassistant.server.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class HomeFilmControllerTest {
    @Test
    void groupsRenditionsAndRejectsUnrelatedOrStaleFiles(@TempDir Path data) throws Exception {
        var controller = new HomeFilmController(data.toString(), new ObjectMapper());
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        Path root = Files.createDirectory(data.resolve("home-playback"));
        Path cache = Files.createDirectory(data.resolve("home-renditions"));
        Path clip = Files.writeString(root.resolve("01-山.mp4"), "master");
        String key = "6-" + Files.getLastModifiedTime(clip).toMillis();
        Files.writeString(cache.resolve(key + "-01-山.720.mp4"), "small");
        Files.writeString(root.resolve("01-山.1080.mp4"), "large");
        Files.writeString(root.resolve("01-山.480.mp4"), "unlisted");
        Files.writeString(root.resolve("02.720.mp4"), "orphan");
        assertThat(controller.list().getBody()).hasSize(1);
        assertThat(controller.list().getBody().get(0).variants()).containsOnlyKeys("720", "1080");
        String url = "/api/attractions/home-film";
        mvc.perform(get(url).param("file", "01-山.720.mp4").header("Range", "bytes=1-3"))
                .andExpect(status().isPartialContent())
                .andExpect(content().bytes("mal".getBytes()));
        mvc.perform(get(url).param("file", "01-山.1080.mp4"))
                .andExpect(status().isOk())
                .andExpect(content().bytes("large".getBytes()));
        Files.writeString(clip, "updated");
        for (String file :
                new String[] {"01-山.720.mp4", "01-山.480.mp4", "02.720.mp4", "../01-山.1080.mp4"}) {
            mvc.perform(get(url).param("file", file)).andExpect(status().isNotFound());
        }
    }

    @Test
    void rejectsLinkedFilmsAndRenditions(@TempDir Path data) throws Exception {
        var controller = new HomeFilmController(data.toString(), new ObjectMapper());
        Path legacy = Files.createDirectory(data.resolve("home-films"));
        Path clip = Files.writeString(legacy.resolve("01-山.mp4"), "master");
        try {
            Files.createSymbolicLink(legacy.resolve("02-link.mp4"), clip);
        } catch (FileSystemException e) {
            // Windows 未授予创建符号链接权限时，仍保留其余播放和文件访问测试。
            if (java.io.File.separatorChar != '\\'
                    || e.getReason() == null
                    || !e.getReason().matches("(?i).*(特权|privilege).*")) {
                throw e;
            }
            Assumptions.abort("Windows 当前用户没有创建符号链接的权限");
        }
        assertThat(controller.list().getBody()).hasSize(1);
        assertThat(controller.media("02-link.mp4").getStatusCode().value()).isEqualTo(404);
        Path root = Files.createDirectory(data.resolve("home-playback"));
        clip = Files.writeString(root.resolve("01-山.mp4"), "master");
        Files.createSymbolicLink(root.resolve("03.mp4"), clip);
        assertThat(controller.list().getBody()).hasSize(1);
        assertThat(controller.media("03.mp4").getStatusCode().value()).isEqualTo(404);
        Files.createSymbolicLink(root.resolve("01-山.1080.mp4"), clip);
        assertThat(controller.list().getBody().get(0).variants()).isEmpty();
        assertThat(controller.media("01-山.1080.mp4").getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void switchesToPublicPlaybackAfterInitialSync(@TempDir Path data) throws Exception {
        var controller = new HomeFilmController(data.toString(), new ObjectMapper());
        Path legacy = Files.createDirectory(data.resolve("home-films"));
        Files.writeString(legacy.resolve("old.mp4"), "old");
        assertThat(controller.media("old.mp4").getStatusCode().value()).isEqualTo(200);
        Path playback = Files.createDirectory(data.resolve("home-playback"));
        Files.writeString(playback.resolve("new.mp4"), "new");
        assertThat(controller.list().getBody())
                .extracting(HomeFilmController.Film::file)
                .containsExactly("new.mp4");
        assertThat(controller.media("new.mp4").getStatusCode().value()).isEqualTo(200);
        assertThat(controller.media("old.mp4").getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void tracksFilesAndServesOnlyPlaybackAssets(@TempDir Path data) throws Exception {
        var controller = new HomeFilmController(data.toString(), new ObjectMapper());
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        assertThat(controller.list().getBody()).isEmpty();
        Path root = Files.createDirectory(data.resolve("home-films"));
        Path clip = Files.writeString(root.resolve("01-山.mp4"), "frames");
        Files.writeString(root.resolve("credits.json"), "{\"01-山.mp4\":\"m-123\"}");
        Files.writeString(root.resolve("01-山.thumb.jpg"), "thumb");
        Files.createFile(root.resolve("empty.mp4"));
        var first = controller.list().getBody();
        assertThat(first).hasSize(1);
        assertThat(first.get(0).thumb()).isTrue();
        assertThat(first.get(0).source()).isEqualTo("m-123");
        String url = "/api/attractions/home-film";
        mvc.perform(get(url).param("file", "01-山.mp4").header("Range", "bytes=0-2"))
                .andExpect(status().isPartialContent())
                .andExpect(content().bytes("fra".getBytes()));
        for (String name : new String[] {"../01-山.mp4", "credits.json", "01-山.jpg"}) {
            mvc.perform(get(url).param("file", name)).andExpect(status().isNotFound());
        }
        Files.writeString(clip, "replaced");
        assertThat(controller.list().getBody()).isNotEqualTo(first);
        Files.delete(clip);
        assertThat(controller.list().getBody()).isEmpty();
        mvc.perform(get(url).param("file", "01-山.thumb.jpg")).andExpect(status().isNotFound());
    }
}
