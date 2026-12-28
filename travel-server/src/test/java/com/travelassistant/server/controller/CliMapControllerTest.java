package com.travelassistant.server.controller;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.infrastructure.amap.AmapClient;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class CliMapControllerTest {
    final AmapClient amap = mock(AmapClient.class);
    final CliMapController controller =
            new CliMapController(
                    amap, new RestTemplateBuilder(), new ObjectMapper(), "test-map-key");
    MockRestServiceServer server =
            MockRestServiceServer.bindTo(
                            (RestTemplate) ReflectionTestUtils.getField(controller, "http"))
                    .build();
    final CliMapController.Request overview =
            new CliMapController.Request("北京", List.of("故宫", "天坛"), "OVERVIEW", null, null, null);

    void geocodes() {
        when(amap.geocode("故宫", "北京")).thenReturn("116.397000,39.918000");
        when(amap.geocode("天坛", "北京")).thenReturn("116.410000,39.880000");
    }

    byte[] png() throws Exception {
        var out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(
                new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    @Test
    void webBaseUsesExplicitCenterWithoutGeocoding() throws Exception {
        var out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(
                new BufferedImage(800, 400, BufferedImage.TYPE_INT_RGB), "png", out);
        server.expect(
                        requestTo(
                                containsString(
                                        "location=114.300000,30.590000&zoom=12&size=400*200&scale=2")))
                .andRespond(withSuccess(out.toByteArray(), MediaType.IMAGE_PNG));
        assertThat(controller.base(114.3, 30.59, 12, 400, 200).getBody())
                .isEqualTo(out.toByteArray());
        verifyNoInteractions(amap);
        server.verify();
    }

    @Test
    void webBaseRejectsBadInputAndProviderErrors() {
        assertThatThrownBy(() -> controller.base(Double.NaN, 30, 12, 400, 200))
                .hasMessageContaining("400");
        assertThatThrownBy(() -> controller.base(114, 30, 12, 1025, 200))
                .hasMessageContaining("400");
        server.expect(requestTo(containsString("/staticmap?")))
                .andRespond(withSuccess("{\"key\":\"test-map-key\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> controller.base(114, 30, 12, 400, 200))
                .hasMessageContaining("503")
                .hasMessageNotContaining("test-map-key");
        server.verify();
    }

    @Test
    void overviewContainsImageAndExplicitlyIsNotNavigation() throws Exception {
        geocodes();
        server.expect(requestTo(containsString("/staticmap?")))
                .andRespond(withSuccess(png(), MediaType.IMAGE_PNG));
        var data = controller.render(overview);
        assertThat(data.get("image")).isNotNull();
        assertThat(data.get("notice").toString()).contains("不代表沿道路导航");
        assertThat(data.toString()).doesNotContain("test-map-key");
        server.verify();
    }

    @Test
    void missingRoadGeometryDoesNotFallBackToStraightLine() {
        geocodes();
        server.expect(requestTo(containsString("/direction/driving")))
                .andRespond(
                        withSuccess(
                                "{\"status\":\"1\",\"route\":{\"paths\":[{\"steps\":[]}]}}",
                                MediaType.APPLICATION_JSON));
        assertThatThrownBy(
                        () ->
                                controller.render(
                                        new CliMapController.Request(
                                                "北京",
                                                overview.names(),
                                                "DRIVING",
                                                null,
                                                null,
                                                null)))
                .hasMessageContaining("不能使用直线冒充导航");
        server.verify();
    }

    @Test
    void providerErrorNeverLeaksKeyOrBody() {
        geocodes();
        server.expect(requestTo(containsString("/staticmap?")))
                .andRespond(withSuccess("{\"key\":\"test-map-key\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> controller.render(overview))
                .hasMessageNotContaining("test-map-key")
                .hasMessageContaining("地图图片未返回");
    }

    @Test
    void rejectsUnboundedOrUnsupportedRequests() {
        assertThatThrownBy(
                        () ->
                                controller.render(
                                        new CliMapController.Request(
                                                "北京", List.of("故宫"), "TRANSIT", null, null, null)))
                .hasMessageContaining("地图模式");
        assertThatThrownBy(
                        () ->
                                controller.render(
                                        new CliMapController.Request(
                                                "北京",
                                                java.util.Collections.nCopies(11, "故宫"),
                                                "OVERVIEW",
                                                null,
                                                null,
                                                null)))
                .hasMessageContaining("1至10");
        verifyNoInteractions(amap);
    }

    @Test
    void invalidViewportNeverCallsProvider() {
        for (var request :
                List.of(
                        new CliMapController.Request(
                                "北京", overview.names(), "OVERVIEW", 2, null, null),
                        new CliMapController.Request(
                                "北京", overview.names(), "OVERVIEW", 18, null, null),
                        new CliMapController.Request(
                                "北京", overview.names(), "OVERVIEW", null, 116.0, null),
                        new CliMapController.Request(
                                "北京", overview.names(), "OVERVIEW", null, null, 39.0),
                        new CliMapController.Request(
                                "北京", overview.names(), "OVERVIEW", null, Double.NaN, 39.0),
                        new CliMapController.Request(
                                "北京", overview.names(), "OVERVIEW", null, 116.0, Double.NaN),
                        new CliMapController.Request(
                                "北京", overview.names(), "OVERVIEW", null, 181.0, 39.0),
                        new CliMapController.Request(
                                "北京", overview.names(), "OVERVIEW", null, 116.0, 86.0))) {
            assertThatThrownBy(() -> controller.render(request))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        }
        verifyNoInteractions(amap);
        server.verify();
    }

    @Test
    void onePointSupportsDefaultModeAndExplicitViewport() throws Exception {
        when(amap.geocode("故宫", "北京")).thenReturn("116.397000,39.918000");
        server.expect(requestTo(containsString("zoom=12&location=116.397000,39.918000")))
                .andRespond(withSuccess(png(), MediaType.IMAGE_PNG));
        var result =
                controller.render(
                        new CliMapController.Request(
                                "北京", List.of("故宫"), null, 12, 116.397, 39.918, 800, 600));
        assertThat(result.get("points")).asList().hasSize(1);
        assertThat(result.get("notice").toString()).contains("不代表沿道路导航");
        assertThat(result.toString()).doesNotContain("test-map-key");
        server.verify();
    }

    @Test
    void walkingMapUsesRoadGeometry() throws Exception {
        geocodes();
        server.expect(requestTo(containsString("/direction/walking")))
                .andRespond(
                        withSuccess(
                                "{\"status\":\"1\",\"route\":{\"paths\":[{\"steps\":[{\"polyline\":\"116.397,39.918;116.410,39.880\"}]}]}}",
                                MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/staticmap?")))
                .andRespond(withSuccess(png(), MediaType.IMAGE_PNG));
        var result =
                controller.render(
                        new CliMapController.Request(
                                "北京", overview.names(), "WALKING", null, null, null));
        assertThat(result.get("notice").toString()).contains("道路规划路径");
        server.verify();
    }
}
