package com.travelassistant.server.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpotGuideControllerTest {
    @Test
    void catalogUsesOnlyAvailableLocalPointsAndRefreshesWithGuides(@TempDir Path dir)
            throws Exception {
        var api = new SpotGuideController(new ObjectMapper(), dir.toString());
        assertThat(api.albums()).isEmpty();
        Path images = Files.createDirectory(dir.resolve("spot-images"));
        String portrait = "a".repeat(64) + ".jpg";
        String landscape = "b".repeat(64) + ".jpg";
        String thumb = "c".repeat(64) + ".webp";
        for (String file : List.of(portrait, landscape, thumb))
            Files.createFile(images.resolve(file));
        Path file = dir.resolve("spot-guides.json");
        Files.writeString(
                file,
                """
                {"guides":{
                   "武汉/黄鹤楼":[
                     {"name":"主楼","local":"%s","width":1000,"height":1500},
                     {"name":"白云阁","local":"%s","previewLocal":"%s","width":1600,"height":1000},
                     {"name":"缺图","local":"%s"},
                     {"name":"错误路径","local":"../%s"}],
                   "其他/无看点":[{"local":"%s"}],
                   "其他/无图":[{"name":"主楼"}]
                }}
                """
                        .formatted(
                                portrait,
                                landscape,
                                thumb,
                                "d".repeat(64) + ".jpg",
                                thumb,
                                portrait));
        assertThat(api.albums())
                .containsExactly(
                        new SpotGuideController.Album("武汉", "黄鹤楼", thumb, List.of("主楼", "白云阁")));
        var detail = new ObjectMapper().valueToTree(api.guide("武汉", "黄鹤楼"));
        assertThat(detail.size()).isEqualTo(2);
        assertThat(detail.path(1).path("previewLocal").asText()).isEqualTo(thumb);
        Files.delete(images.resolve(thumb));
        var withoutPreview = new ObjectMapper().valueToTree(api.guide("武汉", "黄鹤楼"));
        assertThat(withoutPreview.path(1).has("previewLocal")).isFalse();
        assertThat(withoutPreview.path(1).path("local").asText()).isEqualTo(landscape);
        var previous = Files.getLastModifiedTime(file);
        Files.writeString(
                file,
                """
                {"guides":{"另一城/黄鹤楼":[{"name":"牌坊","local":"%s","previewLocal":"bad"}]}}
                """
                        .formatted(portrait));
        Files.setLastModifiedTime(file, FileTime.fromMillis(previous.toMillis() + 2000));
        assertThat(api.albums())
                .containsExactly(
                        new SpotGuideController.Album("另一城", "黄鹤楼", portrait, List.of("牌坊")));
    }

    @Test
    void readsOnlyExactLocalMatchesAndRefreshes(@TempDir Path dir) throws Exception {
        var api = new SpotGuideController(new ObjectMapper(), dir.toString());
        assertThat(api.guide("武汉", "黄鹤楼")).isEqualTo(List.of());
        Files.writeString(
                dir.resolve("spot-guides.json"),
                """
                {"guides":{"武汉/黄鹤楼":[{"name":"白云阁"}]}}
                """);
        assertThat(api.guide("武汉市", "黄鹤楼").toString()).contains("白云阁");
        assertThat(api.guide("其他", "黄鹤楼")).isEqualTo(List.of());
        assertThat(api.guide("武汉", "黄鹤")).isEqualTo(List.of());
        Files.writeString(
                dir.resolve("spot-wiki-covers.json"),
                """
                {"杭州/西湖":{"local":"cover.jpg"}}
                """);
        assertThat(api.guide("杭州", "西湖").toString()).contains("cover.jpg");
        assertThat(api.image("../accounts.json").getStatusCode().value()).isEqualTo(404);
        String file = "a".repeat(64) + ".jpg";
        Files.write(
                Files.createDirectory(dir.resolve("spot-images")).resolve(file), new byte[] {1, 2});
        assertThat(api.image(file).getStatusCode().value()).isEqualTo(200);
    }
}
