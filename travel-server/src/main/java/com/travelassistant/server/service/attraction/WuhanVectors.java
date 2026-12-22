package com.travelassistant.server.service.attraction;

import static java.util.Map.of;

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.*;
import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;

final class WuhanVectors implements AutoCloseable {
    private static final String ALIAS = "travel_wuhan_bge_v1";
    private static final String CITY = "420100";
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http;
    private final OrtEnvironment env;
    private final OrtSession session;
    private final HuggingFaceTokenizer tokenizer;
    private String collection;

    WuhanVectors(Path dir) throws Exception {
        Path model = dir.resolve("model.onnx"), tokens = dir.resolve("tokenizer.json");
        check(model, "69a0b846f4f116b5e6aabf9546ea6754d02264f3211a13a1bd69b31b8040749a");
        check(tokens, "48cea5d44424912a6fd1ea647bf4fe50b55ab8b1e5879c3275f80e339e8fae26");
        env = OrtEnvironment.getEnvironment();
        tokenizer =
                HuggingFaceTokenizer.newInstance(
                        tokens, of("maxLength", "512", "truncation", "true"));
        try (var options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(2);
            options.setInterOpNumThreads(1);
            session = env.createSession(model.toString(), options);
        } catch (Exception | LinkageError ex) {
            tokenizer.close();
            throw ex;
        }
        http =
                HttpClient.newBuilder()
                        .proxy(HttpClient.Builder.NO_PROXY)
                        .connectTimeout(Duration.ofMillis(300))
                        .build();
    }

    private static void check(Path path, String expected) throws Exception {
        var md = MessageDigest.getInstance("SHA-256");
        try (var in = new java.security.DigestInputStream(Files.newInputStream(path), md)) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
        }
        if (!HexFormat.of().formatHex(md.digest()).equals(expected))
            throw new IllegalStateException("BGE checksum");
    }

    float[] embed(String text) throws Exception {
        var e = tokenizer.encode(text);
        try (var ids = OnnxTensor.createTensor(env, new long[][] {e.getIds()});
                var mask = OnnxTensor.createTensor(env, new long[][] {e.getAttentionMask()});
                var types = OnnxTensor.createTensor(env, new long[][] {e.getTypeIds()})) {
            var inputs =
                    new HashMap<>(
                            of("input_ids", ids, "attention_mask", mask, "token_type_ids", types));
            inputs.keySet().retainAll(session.getInputNames());
            try (var out = session.run(inputs)) {
                float[] v =
                        ((float[][][]) out.get("last_hidden_state").orElseThrow().getValue())[0][0];
                double norm = 0;
                for (float x : v) norm += x * x;
                if (v.length != 512 || !Double.isFinite(norm) || norm <= 0)
                    throw new IllegalStateException("BGE output");
                norm = Math.sqrt(norm);
                for (int i = 0; i < v.length; i++) v[i] /= norm;
                return v;
            }
        }
    }

    private JsonNode request(String method, String path, Object body) throws Exception {
        var req =
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://127.0.0.1:6333"
                                                + (method.equals("GET") && path.equals("/aliases")
                                                        ? ""
                                                        : "/collections")
                                                + path))
                        .timeout(Duration.ofMillis(path.endsWith("/query") ? 650 : 5000))
                        .header("Content-Type", "application/json")
                        .method(
                                method,
                                body == null
                                        ? HttpRequest.BodyPublishers.noBody()
                                        : HttpRequest.BodyPublishers.ofByteArray(
                                                json.writeValueAsBytes(body)))
                        .build();
        var res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (res.statusCode() != 200) throw new java.io.IOException("Qdrant " + res.statusCode());
        return json.readTree(res.body()).required("result");
    }

    private static String hash(String s) throws Exception {
        return HexFormat.of()
                .formatHex(
                        MessageDigest.getInstance("SHA-256")
                                .digest(s.getBytes(StandardCharsets.UTF_8)));
    }

    // Publish only complete snapshots. Pin reads to the verified physical collection.
    void sync(SortedMap<String, String> docs) throws Exception {
        if (docs.isEmpty()) throw new IllegalStateException("No Wuhan documents");
        String version = hash("bge69a0-token48ce-cls-v1" + json.writeValueAsString(docs));
        String prefix = "wh_" + version.substring(0, 12) + "_";
        String old = null;
        for (var a : request("GET", "/aliases", null).required("aliases")) {
            if (ALIAS.equals(a.path("alias_name").asText()))
                old = a.required("collection_name").asText();
        }
        if (old != null && old.matches(prefix + "[a-f0-9]{8}") && valid(old, docs, version)) {
            collection = old;
            return;
        }
        String next = prefix + UUID.randomUUID().toString().substring(0, 8);
        String root = "/" + next;
        request("PUT", root, of("vectors", of("size", 512, "distance", "Cosine")));
        request(
                "PUT",
                root + "/index?wait=true",
                of("field_name", "city_key", "field_schema", "keyword"));
        List<Object> batch = new ArrayList<>();
        int count = 0;
        for (var entry : docs.entrySet()) {
            String id = entry.getKey(), text = entry.getValue();
            batch.add(
                    of(
                            "id",
                            UUID.nameUUIDFromBytes((id + ":0").getBytes(StandardCharsets.UTF_8)),
                            "vector",
                            embed(text),
                            "payload",
                            of(
                                    "attraction_id",
                                    id,
                                    "city_key",
                                    CITY,
                                    "chunk",
                                    0,
                                    "grade",
                                    "A",
                                    "digest",
                                    hash(text),
                                    "version",
                                    version)));
            if (++count == docs.size() || batch.size() == 10) {
                request("PUT", root + "/points?wait=true", of("points", batch));
                batch.clear();
            }
        }
        if (!valid(next, docs, version)) throw new IllegalStateException("Coverage");
        collection = next;
        if (search("湖边散步").isEmpty()) throw new IllegalStateException("Probe");
        List<Object> actions = new ArrayList<>();
        if (old != null) actions.add(of("delete_alias", of("alias_name", ALIAS)));
        actions.add(of("create_alias", of("collection_name", next, "alias_name", ALIAS)));
        request("POST", "/aliases", of("actions", actions));
    }

    private boolean valid(String name, Map<String, String> docs, String version) throws Exception {
        var info = request("GET", "/" + name, null);
        var vectors = info.at("/config/params/vectors");
        if (info.path("points_count").asInt() != docs.size()
                || vectors.path("size").asInt() != 512
                || !"Cosine".equals(vectors.path("distance").asText())) return false;
        var ids = new HashSet<>(docs.keySet());
        for (var point :
                request(
                                "POST",
                                "/" + name + "/points/scroll",
                                of("limit", docs.size(), "with_payload", true))
                        .required("points")) {
            var p = point.path("payload");
            String id = p.path("attraction_id").asText();
            if (!ids.remove(id)
                    || !CITY.equals(p.path("city_key").asText())
                    || !version.equals(p.path("version").asText())
                    || !hash(docs.get(id)).equals(p.path("digest").asText())) return false;
        }
        return ids.isEmpty();
    }

    List<String> search(String q) throws Exception {
        var filter = of("must", List.of(of("key", "city_key", "match", of("value", CITY))));
        var result =
                request(
                        "POST",
                        "/" + collection + "/points/query",
                        of(
                                "query",
                                embed("为这个句子生成表示以用于检索相关文章：" + q),
                                "filter",
                                filter,
                                "limit",
                                30,
                                "with_payload",
                                true));
        var ids = new LinkedHashSet<String>();
        for (var hit : result.required("points"))
            ids.add(hit.required("payload").required("attraction_id").asText());
        return List.copyOf(ids);
    }

    public void close() throws Exception {
        tokenizer.close();
        session.close();
        http.close();
    }
}
