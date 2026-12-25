package com.resume.analyzer.service;

import com.resume.analyzer.common.constant.AsyncTaskStreamConstants;
import com.resume.analyzer.entity.KnowledgeDoc;
import com.resume.analyzer.mapper.KnowledgeChunkMapper;
import com.resume.analyzer.mapper.KnowledgeDocMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamListener;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;
import org.springframework.data.redis.stream.Subscription;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

/**
 * 知识库向量化 Stream 消费者：拉取 MinIO、分块、批量 Embedding、写 Redis 向量索引。
 * 对齐示例 {@code VectorizeStreamConsumer}（ACK、重试、退避）。
 */
@Service
@ConditionalOnProperty(name = "knowledge.vectorize.consumer-enabled", havingValue = "true", matchIfMissing = true)
public class KnowledgeVectorizeStreamConsumer implements InitializingBean, StreamListener<String, MapRecord<String, String, String>> {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeVectorizeStreamConsumer.class);

    private final StreamMessageListenerContainer<String, MapRecord<String, String, String>> container;
    private final StringRedisTemplate redisTemplate;
    private final KnowledgeDocMapper knowledgeDocMapper;
    private final KnowledgeChunkMapper knowledgeChunkMapper;
    private final KnowledgeService knowledgeService;
    private final KnowledgeVectorizeTaskService taskService;

    private final String streamKey;
    private final String group;
    private final String consumerName;
    private final int maxRetries;

    private Subscription subscription;

    public KnowledgeVectorizeStreamConsumer(
            @Qualifier("knowledgeVectorizeStreamContainer") StreamMessageListenerContainer<String, MapRecord<String, String, String>> container,
            StringRedisTemplate redisTemplate,
            KnowledgeDocMapper knowledgeDocMapper,
            KnowledgeChunkMapper knowledgeChunkMapper,
            KnowledgeService knowledgeService,
            KnowledgeVectorizeTaskService taskService,
            @Value("${knowledge.vectorize.stream-key:" + AsyncTaskStreamConstants.KB_VECTORIZE_STREAM_KEY + "}") String streamKey,
            @Value("${knowledge.vectorize.stream-group:" + AsyncTaskStreamConstants.KB_VECTORIZE_GROUP_NAME + "}") String group,
            @Value("${knowledge.vectorize.consumer-name:}") String consumerName,
            @Value("${knowledge.vectorize.max-retries:" + AsyncTaskStreamConstants.MAX_RETRY_COUNT + "}") int maxRetries
    ) {
        this.container = container;
        this.redisTemplate = redisTemplate;
        this.knowledgeDocMapper = knowledgeDocMapper;
        this.knowledgeChunkMapper = knowledgeChunkMapper;
        this.knowledgeService = knowledgeService;
        this.taskService = taskService;
        this.streamKey = streamKey;
        this.group = group;
        this.consumerName = (consumerName != null && !consumerName.isBlank())
                ? consumerName
                : (AsyncTaskStreamConstants.KB_VECTORIZE_CONSUMER_PREFIX + UUID.randomUUID().toString().substring(0, 8));
        this.maxRetries = Math.max(0, maxRetries);
    }

    @Override
    public void afterPropertiesSet() {
        ensureGroup();
        container.start();
        Consumer consumer = Consumer.from(group, consumerName);
        StreamOffset<String> offset = StreamOffset.create(streamKey, ReadOffset.lastConsumed());
        subscription = container.receive(consumer, offset, this);
        log.info("知识库向量化消费者已订阅 stream={}, group={}, consumer={}", streamKey, group, consumerName);
    }

    private void ensureGroup() {
        try {
            redisTemplate.opsForStream().createGroup(streamKey, ReadOffset.latest(), group);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onMessage(MapRecord<String, String, String> message) {
        RecordId id = message.getId();
        Map<String, String> body = message.getValue();

        Long docId = parseLong(body.get(AsyncTaskStreamConstants.FIELD_KB_ID));
        Long userId = parseLong(body.get(AsyncTaskStreamConstants.FIELD_USER_ID));
        int retry = (int) Math.max(0, parseLong(body.get(AsyncTaskStreamConstants.FIELD_RETRY)) == null
                ? 0
                : parseLong(body.get(AsyncTaskStreamConstants.FIELD_RETRY)));

        if (docId == null || userId == null) {
            log.warn("知识库向量化消息字段缺失，ACK 丢弃 messageId={}", id);
            ack(id);
            return;
        }

        KnowledgeDoc doc = knowledgeDocMapper.findById(docId).orElse(null);
        if (doc == null) {
            log.info("知识库向量化：文档已不存在 docId={}，ACK", docId);
            ack(id);
            return;
        }
        if (!userId.equals(doc.getUserId())) {
            log.warn("知识库向量化：userId 不匹配 docId={}，ACK", docId);
            ack(id);
            return;
        }

        if ("completed".equalsIgnoreCase(doc.getStatus())
                && knowledgeChunkMapper.countByKnowledgeDocId(docId) > 0) {
            log.info("知识库向量化：已完成且已有分块，跳过重复任务 docId={}", docId);
            ack(id);
            return;
        }

        String filePath = firstNonBlank(body.get(AsyncTaskStreamConstants.FIELD_FILE_PATH), doc.getFilePath());
        String format = firstNonBlank(body.get(AsyncTaskStreamConstants.FIELD_FORMAT), doc.getFormat());

        if (filePath == null || filePath.isBlank()) {
            log.warn("知识库向量化：filePath 为空 docId={}", docId);
            knowledgeService.markDocFailed(docId, "向量化失败：文件路径为空");
            ack(id);
            return;
        }

        if ("failed".equalsIgnoreCase(doc.getStatus())) {
            knowledgeService.prepareFailedDocForVectorizeRetry(docId, userId);
        }

        knowledgeService.processDocChunks(docId, userId, filePath, format);

        KnowledgeDoc after = knowledgeDocMapper.findById(docId).orElse(null);
        if (after != null && "failed".equalsIgnoreCase(after.getStatus())) {
            onFailure(docId, userId, filePath, format, retry, id, "处理结束后状态为 failed");
        } else {
            ack(id);
            log.info("知识库向量化任务 ACK docId={}", docId);
        }
    }

    private void onFailure(Long docId, Long userId, String filePath, String format, int retry, RecordId id, String reason) {
        if (retry >= maxRetries) {
            log.warn("知识库向量化已达最大重试 docId={}, retries={}, reason={}", docId, retry, reason);
            ack(id);
            return;
        }
        ack(id);
        int next = retry + 1;
        sleepBeforeRetry(next);
        taskService.enqueue(docId, userId, filePath, format, next);
        log.info("知识库向量化已重新入队 docId={}, nextRetry={}/{}", docId, next, maxRetries);
    }

    private void ack(RecordId id) {
        try {
            redisTemplate.opsForStream().acknowledge(streamKey, group, id);
        } catch (Exception ignored) {
        }
    }

    private static void sleepBeforeRetry(int retryCount) {
        long delayMs;
        if (retryCount <= 1) delayMs = 1000L;
        else if (retryCount == 2) delayMs = 5000L;
        else delayMs = 15_000L;
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    private static Long parseLong(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a;
        if (b != null && !b.isBlank()) return b;
        return a != null ? a : b;
    }

}
