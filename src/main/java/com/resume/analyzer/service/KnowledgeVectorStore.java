package com.resume.analyzer.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.exceptions.JedisDataException;
import redis.clients.jedis.search.*;
import redis.clients.jedis.search.schemafields.*;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Redis Stack 向量存储：基于 RediSearch 的 HNSW 向量索引。
 * 需运行 Redis Stack（含 RediSearch 模块）。
 * <p>删除文档后须与 DB 一致：见 {@link #purgeStaleVectorsForUser(long, java.util.Set)}，避免孤儿键被 RAG 命中。</p>
 */
@Service
public class KnowledgeVectorStore {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeVectorStore.class);

    /** 单条向量检索结果（用于与 MySQL 分块表对账） */
    public record VectorHit(long chunkId, String content, double similarity) {}
    private static final String INDEX_NAME = "idx:knowledge_chunk";
    private static final String KEY_PREFIX = "chunk:";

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
            log.warn("Redis Stack 连接失败，向量检索将不可用: {}", e.getMessage());
            jedis = null;
        }
    }

    @PreDestroy
    public void destroy() {
        if (jedis != null) {
            jedis.close();
        }
    }

    /** 设置向量维度（需与 Embedding 模型一致） */
    public void setVectorDim(int dim) {
        this.vectorDim = dim > 0 ? dim : 1536;
    }

    /** 是否可用 */
    public boolean isAvailable() {
        return jedis != null;
    }

    /** 确保索引存在 */
    public void ensureIndex() {
        if (jedis == null) return;
        try {
            try {
                jedis.ftInfo(INDEX_NAME);
                return;
            } catch (JedisDataException e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                if (!(msg.contains("no such index") || msg.contains("Unknown index name") || msg.contains("Unknown Index name"))) throw e;
            }
            SchemaField[] schema = {
                TextField.of("content"),
                TagField.of("user_id"),
                VectorField.builder()
                    .fieldName("embedding")
                    .algorithm(redis.clients.jedis.search.schemafields.VectorField.VectorAlgorithm.HNSW)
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
            log.info("Redis 向量索引 {} 创建成功，维度 {}", INDEX_NAME, vectorDim);
        } catch (Exception e) {
            log.warn("创建向量索引失败: {}", e.getMessage());
        }
    }

    /** 保存分块向量 */
    public void saveVector(long chunkId, long userId, String content, float[] embedding) {
        if (jedis == null || embedding == null || embedding.length != vectorDim) return;
        ensureIndex();
        String key = KEY_PREFIX + chunkId;
        byte[] vecBytes = floatsToBytes(embedding);
        jedis.hset(key, Map.of(
            "content", content != null ? content : "",
            "user_id", String.valueOf(userId)
        ));
        jedis.hset(key.getBytes(), "embedding".getBytes(), vecBytes);
    }

    /**
     * 向量检索：返回候选 hit（含 chunkId，便于与 DB 校验，过滤已删分块）。
     *
     * @param candidateLimit 最多返回多少条候选（去重后），实际 RAG 会在校验后再截断 topK
     */
    public List<VectorHit> searchHits(long userId, float[] queryEmbedding, int candidateLimit) {
        return searchHits(userId, queryEmbedding, candidateLimit, 0);
    }

    /**
     * 向量检索：按最小相似度过滤。RediSearch COSINE 返回距离，similarity=1-distance。
     */
    public List<VectorHit> searchHits(long userId, float[] queryEmbedding, int candidateLimit, double minSimilarity) {
        List<VectorHit> result = new ArrayList<>();
        if (jedis == null || queryEmbedding == null || queryEmbedding.length != vectorDim) return result;
        if (candidateLimit <= 0) return result;
        try {
            ensureIndex();
            byte[] vecBytes = floatsToBytes(queryEmbedding);
            int knn = Math.min(Math.max(candidateLimit * 2, candidateLimit + 8), 48);
            Query q = new Query("(@user_id:{" + userId + "})=>[KNN " + knn + " @embedding $BLOB AS score]")
                .returnFields("content", "score")
                .addParam("BLOB", vecBytes)
                .setSortBy("score", true)
                .dialect(2);
            SearchResult sr = jedis.ftSearch(INDEX_NAME, q);
            Set<Long> seenChunkIds = new HashSet<>();
            Set<String> seenNorm = new HashSet<>();
            for (Document doc : sr.getDocuments()) {
                Long chunkId = parseChunkKey(doc.getId());
                if (chunkId == null) continue;
                String content = doc.getString("content");
                if (content == null || content.isBlank()) continue;
                double similarity = parseSimilarity(doc.getString("score"));
                if (minSimilarity > 0 && similarity < minSimilarity) continue;
                if (!seenChunkIds.add(chunkId)) continue;
                String norm = normalizeForDedupe(content);
                if (!seenNorm.add(norm)) continue;
                result.add(new VectorHit(chunkId, content.trim(), similarity));
                if (result.size() >= candidateLimit) break;
            }
        } catch (Exception e) {
            log.warn("向量检索失败: {}", e.getMessage());
        }
        return result;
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

    private static String normalizeForDedupe(String s) {
        return s.trim().replaceAll("\\s+", " ");
    }

    private static Long parseChunkKey(String redisDocId) {
        if (redisDocId == null || !redisDocId.startsWith(KEY_PREFIX)) return null;
        try {
            return Long.parseLong(redisDocId.substring(KEY_PREFIX.length()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 级联清理：删除「Redis 中存在但已不在 DB 分块表」的向量键（示例 KnowledgeBaseDeleteService 向量级联思路）。
     *
     * @param validChunkIds 当前用户在库中仍存在的分块 id；不在集合内的 chunk:* 将被 DEL
     * @return 删除的键数量
     */
    public int purgeStaleVectorsForUser(long userId, Set<Long> validChunkIds) {
        if (jedis == null) return 0;
        Set<Long> valid = validChunkIds != null ? validChunkIds : Set.of();
        int removed = 0;
        try {
            ensureIndex();
            final int page = 400;
            List<String> toDelete = new ArrayList<>();
            int offset = 0;
            while (true) {
                Query q = new Query("@user_id:{" + userId + "}")
                    .limit(offset, page)
                    .dialect(2);
                SearchResult sr = jedis.ftSearch(INDEX_NAME, q);
                List<Document> docs = sr.getDocuments();
                if (docs == null || docs.isEmpty()) break;
                for (Document doc : docs) {
                    Long chunkId = parseChunkKey(doc.getId());
                    if (chunkId == null) continue;
                    if (!valid.contains(chunkId)) {
                        toDelete.add(doc.getId());
                    }
                }
                if (docs.size() < page) break;
                offset += page;
            }
            for (String key : toDelete) {
                jedis.del(key);
                removed++;
            }
            if (removed > 0) {
                log.info("Redis 知识库向量孤儿清理完成 userId={}, removedKeys={}", userId, removed);
            }
        } catch (Exception e) {
            log.warn("purgeStaleVectorsForUser 失败 userId={}: {}", userId, e.getMessage());
        }
        return removed;
    }

    /** 按 chunkId 列表删除 */
    public void deleteByChunkIds(List<Long> chunkIds) {
        if (chunkIds == null || chunkIds.isEmpty()) return;
        if (jedis == null) {
            log.warn("deleteByChunkIds: Redis 不可用，向量键未删除，请稍后使用「同步清理向量」接口对齐");
            return;
        }
        for (Long id : chunkIds) {
            if (id != null) {
                jedis.del(KEY_PREFIX + id);
            }
        }
    }

    private static byte[] floatsToBytes(float[] floats) {
        byte[] bytes = new byte[Float.BYTES * floats.length];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().put(floats);
        return bytes;
    }
}
