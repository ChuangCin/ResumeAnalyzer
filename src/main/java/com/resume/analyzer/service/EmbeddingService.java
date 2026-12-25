package com.resume.analyzer.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * OpenAI 兼容的 Embedding API：用于将文本转为向量。
 * 支持 OpenAI、国内兼容接口（如 DashScope、智谱等）。
 */
@Service
public class EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    /** 与参考知识库模块一致：多数兼容接口（智谱/DashScope 等）单批条数上限约 10 */
    private static final int MAX_EMBED_BATCH = 10;

    @Value("${embedding.api-url:}")
    private String apiUrl;

    @Value("${embedding.api-key:}")
    private String apiKey;

    @Value("${embedding.model:text-embedding-3-small}")
    private String model;

    @Value("${embedding.dim:1536}")
    private int dim;

    private final OkHttpClient httpClient = new OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build();

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 是否已配置（api-url 与 api-key 非空） */
    public boolean isEnabled() {
        return apiUrl != null && !apiUrl.isBlank() && apiKey != null && !apiKey.isBlank();
    }

    /**
     * 单条文本向量化。
     *
     * @return 向量数组，未配置或失败时返回 null
     */
    public float[] embed(String text) {
        if (!isEnabled() || text == null || text.isBlank()) return null;
        try {
            String body = objectMapper.writeValueAsString(Map.of(
                "model", model,
                "input", text
            ));
            Request request = new Request.Builder()
                .url(apiUrl)
                .addHeader("Authorization", "Bearer " + apiKey)
                .addHeader("Content-Type", "application/json")
                .post(RequestBody.create(body, JSON))
                .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    log.warn("Embedding API 请求失败: {} {}", response.code(), response.body() != null ? response.body().string() : "");
                    return null;
                }
                JsonNode root = objectMapper.readTree(response.body().string());
                JsonNode data = root.path("data");
                if (!data.isArray() || data.isEmpty()) return null;
                JsonNode emb = data.get(0).path("embedding");
                if (!emb.isArray()) return null;
                float[] vec = new float[emb.size()];
                for (int i = 0; i < emb.size(); i++) vec[i] = (float) emb.get(i).asDouble();
                return vec;
            }
        } catch (Exception e) {
            log.warn("Embedding 调用异常: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 批量向量化，按 {@link #MAX_EMBED_BATCH} 切段请求，减少 HTTP 往返。
     * 返回与 {@code texts} 等长的列表；单条失败时为 null（调用方可再 {@link #embed(String)} 兜底）。
     */
    public List<float[]> embedBatch(List<String> texts) {
        if (!isEnabled() || texts == null || texts.isEmpty()) {
            return texts == null ? List.of() : Collections.nCopies(texts.size(), null);
        }
        List<float[]> out = new ArrayList<>(texts.size());
        for (int i = 0; i < texts.size(); i += MAX_EMBED_BATCH) {
            int end = Math.min(i + MAX_EMBED_BATCH, texts.size());
            List<String> slice = texts.subList(i, end);
            List<float[]> part = embedBatchSlice(slice);
            out.addAll(part);
        }
        return out;
    }

    private List<float[]> embedBatchSlice(List<String> slice) {
        int expectedDim = getDim();
        try {
            List<float[]> batch = callEmbeddingApiBatch(slice);
            if (batch != null && batch.size() == slice.size()) {
                List<float[]> out = new ArrayList<>(batch);
                for (int i = 0; i < out.size(); i++) {
                    float[] v = out.get(i);
                    if (v == null || v.length != expectedDim) {
                        out.set(i, embed(slice.get(i)));
                    }
                }
                return out;
            }
        } catch (Exception e) {
            log.warn("Embedding 批量请求异常，将逐条重试: {}", e.getMessage());
        }
        List<float[]> fallback = new ArrayList<>(slice.size());
        for (String s : slice) {
            fallback.add(embed(s));
        }
        return fallback;
    }

    /**
     * 单次 HTTP：input 为字符串数组（OpenAI 兼容）。
     */
    private List<float[]> callEmbeddingApiBatch(List<String> slice) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
            "model", model,
            "input", slice
        ));
        Request request = new Request.Builder()
            .url(apiUrl)
            .addHeader("Authorization", "Bearer " + apiKey)
            .addHeader("Content-Type", "application/json")
            .post(RequestBody.create(body, JSON))
            .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                String err = response.body() != null ? response.body().string() : "";
                log.warn("Embedding 批量 API 失败: {} {}", response.code(), err);
                return null;
            }
            JsonNode root = objectMapper.readTree(response.body().string());
            JsonNode data = root.path("data");
            if (!data.isArray() || data.isEmpty()) return null;

            float[][] byIndex = new float[slice.size()][];
            int sequential = 0;
            for (JsonNode item : data) {
                JsonNode emb = item.path("embedding");
                if (!emb.isArray()) continue;
                float[] vec = new float[emb.size()];
                for (int i = 0; i < emb.size(); i++) {
                    vec[i] = (float) emb.get(i).asDouble();
                }
                int idx = item.path("index").isNumber() ? item.get("index").asInt() : sequential++;
                if (idx >= 0 && idx < byIndex.length) {
                    byIndex[idx] = vec;
                }
            }
            List<float[]> list = new ArrayList<>(slice.size());
            for (int i = 0; i < slice.size(); i++) {
                list.add(byIndex[i]);
            }
            return list;
        }
    }

    /** 向量维度（用于 Redis 索引） */
    public int getDim() {
        return dim > 0 ? dim : 1536;
    }

    /**
     * 诊断：真实请求一次智谱 embedding，用于确认是否真的用上智谱向量化。
     * 返回 JSON：enabled, apiUrl, model, configuredDim, success, httpCode, latencyMs, vectorSize, error。
     */
    public Map<String, Object> diagnose(String text) {
        String t = (text != null && !text.isBlank()) ? text.trim() : "测试智谱embedding";
        Map<String, Object> out = new HashMap<>();
        out.put("enabled", isEnabled());
        out.put("apiUrl", apiUrl != null ? apiUrl : "");
        out.put("model", model);
        out.put("configuredDim", getDim());
        if (!isEnabled()) {
            out.put("success", false);
            out.put("error", "未配置 api-url 或 api-key");
            return out;
        }
        long start = System.currentTimeMillis();
        try {
            float[] vec = embed(t);
            int ms = (int) (System.currentTimeMillis() - start);
            out.put("latencyMs", ms);
            if (vec != null) {
                out.put("success", true);
                out.put("httpCode", 200);
                out.put("vectorSize", vec.length);
                out.put("error", null);
            } else {
                out.put("success", false);
                out.put("error", "embed 返回 null（请求失败或解析失败）");
            }
        } catch (Exception e) {
            out.put("success", false);
            out.put("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        }
        return out;
    }
}
