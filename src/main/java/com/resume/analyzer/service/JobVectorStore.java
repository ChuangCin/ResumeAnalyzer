package com.resume.analyzer.service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.exceptions.JedisDataException;
import redis.clients.jedis.search.Document;
import redis.clients.jedis.search.FTCreateParams;
import redis.clients.jedis.search.IndexDataType;
import redis.clients.jedis.search.Query;
import redis.clients.jedis.search.SearchResult;
import redis.clients.jedis.search.schemafields.NumericField;
import redis.clients.jedis.search.schemafields.SchemaField;
import redis.clients.jedis.search.schemafields.TagField;
import redis.clients.jedis.search.schemafields.TextField;
import redis.clients.jedis.search.schemafields.VectorField;

import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 岗位向量索引：复用知识库的 EmbeddingService 模型配置，单独维护岗位向量。
 */
@Service
public class JobVectorStore {

    private static final Logger log = LoggerFactory.getLogger(JobVectorStore.class);
    private static final String INDEX_NAME = "idx:job_vector";
    private static final String KEY_PREFIX = "jobvec:";

    public record JobVectorHit(long jobId, double similarity) {}

    @Value("${spring.data.redis.host:127.0.0.1}")
    private String host;

    @Value("${spring.data.redis.port:6379}")
    private int port;

    @Value("${spring.data.redis.password:}")
    private String password;

    @Value("${spring.data.redis.database:0}")
    private int database;

    private JedisPooled jedis;
    private int vectorDim = 1536;

    @PostConstruct
    public void init() {
        try {
            String uri = (password != null && !password.isBlank())
                    ? "redis://:" + password + "@" + host + ":" + port + "/" + database
                    : "redis://" + host + ":" + port + "/" + database;
            jedis = new JedisPooled(URI.create(uri));
            jedis.ping();
        } catch (Exception e) {
            log.warn("Redis Stack 连接失败，岗位向量召回不可用: {}", e.getMessage());
            jedis = null;
        }
    }

    @PreDestroy
    public void destroy() {
        if (jedis != null) {
            jedis.close();
        }
    }

    public void setVectorDim(int dim) {
        this.vectorDim = dim > 0 ? dim : 1536;
    }

    public boolean isAvailable() {
        return jedis != null;
    }

    public void ensureIndex() {
        if (jedis == null) return;
        try {
            try {
                jedis.ftInfo(INDEX_NAME);
                return;
            } catch (JedisDataException e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                if (!(msg.contains("no such index") || msg.contains("Unknown index name") || msg.contains("Unknown Index name"))) {
                    throw e;
                }
            }
            SchemaField[] schema = {
                    TextField.of("content"),
                    NumericField.of("job_id"),
                    TagField.of("content_hash"),
                    VectorField.builder()
                            .fieldName("embedding")
                            .algorithm(VectorField.VectorAlgorithm.HNSW)
                            .attributes(Map.of(
                                    "TYPE", "FLOAT32",
                                    "DIM", String.valueOf(vectorDim),
                                    "DISTANCE_METRIC", "COSINE"
                            ))
                            .build()
            };
            jedis.ftCreate(INDEX_NAME,
                    FTCreateParams.createParams().addPrefix(KEY_PREFIX).on(IndexDataType.HASH),
                    schema
            );
            log.info("Redis 岗位向量索引 {} 创建成功，维度 {}", INDEX_NAME, vectorDim);
        } catch (Exception e) {
            log.warn("创建岗位向量索引失败: {}", e.getMessage());
        }
    }

    public String getContentHash(long jobId) {
        if (jedis == null) return null;
        try {
            return jedis.hget(KEY_PREFIX + jobId, "content_hash");
        } catch (Exception e) {
            return null;
        }
    }

    public void saveVector(long jobId, String content, String contentHash, float[] embedding) {
        if (jedis == null || embedding == null || embedding.length != vectorDim) return;
        ensureIndex();
        String key = KEY_PREFIX + jobId;
        byte[] vecBytes = floatsToBytes(embedding);
        jedis.hset(key, Map.of(
                "content", content != null ? content : "",
                "job_id", String.valueOf(jobId),
                "content_hash", contentHash != null ? contentHash : ""
        ));
        jedis.hset(key.getBytes(), "embedding".getBytes(), vecBytes);
    }

    public List<JobVectorHit> search(float[] queryEmbedding, int candidateLimit, double minSimilarity) {
        List<JobVectorHit> result = new ArrayList<>();
        if (jedis == null || queryEmbedding == null || queryEmbedding.length != vectorDim || candidateLimit <= 0) {
            return result;
        }
        try {
            ensureIndex();
            byte[] vecBytes = floatsToBytes(queryEmbedding);
            int knn = Math.min(Math.max(candidateLimit * 2, candidateLimit + 8), 100);
            Query q = new Query("*=>[KNN " + knn + " @embedding $BLOB AS score]")
                    .returnFields("job_id", "score")
                    .addParam("BLOB", vecBytes)
                    .setSortBy("score", true)
                    .dialect(2);
            SearchResult sr = jedis.ftSearch(INDEX_NAME, q);
            java.util.Set<Long> seen = new java.util.HashSet<>();
            for (Document doc : sr.getDocuments()) {
                Long jobId = parseJobId(doc);
                if (jobId == null || !seen.add(jobId)) continue;
                double similarity = parseSimilarity(doc.getString("score"));
                if (minSimilarity > 0 && similarity < minSimilarity) continue;
                result.add(new JobVectorHit(jobId, similarity));
                if (result.size() >= candidateLimit) break;
            }
        } catch (Exception e) {
            log.warn("岗位向量检索失败: {}", e.getMessage());
        }
        return result;
    }

    public void deleteJobVector(Long jobId) {
        if (jedis == null || jobId == null) return;
        jedis.del(KEY_PREFIX + jobId);
    }

    private static Long parseJobId(Document doc) {
        if (doc == null) return null;
        Object raw = doc.get("job_id");
        if (raw == null) {
            String id = doc.getId();
            if (id != null && id.startsWith(KEY_PREFIX)) raw = id.substring(KEY_PREFIX.length());
        }
        try {
            return raw == null ? null : Long.parseLong(String.valueOf(raw));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double parseSimilarity(String rawScore) {
        if (rawScore == null || rawScore.isBlank()) return 0;
        try {
            double distance = Double.parseDouble(rawScore);
            double similarity = 1.0d - distance;
            if (Double.isNaN(similarity) || Double.isInfinite(similarity)) return 0;
            return Math.max(0, Math.min(1, similarity));
        } catch (Exception e) {
            return 0;
        }
    }

    private static byte[] floatsToBytes(float[] floats) {
        byte[] bytes = new byte[Float.BYTES * floats.length];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().put(floats);
        return bytes;
    }
}
