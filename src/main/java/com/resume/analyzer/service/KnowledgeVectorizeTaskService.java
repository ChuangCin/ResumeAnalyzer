package com.resume.analyzer.service;

import com.resume.analyzer.common.constant.AsyncTaskStreamConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * 知识库向量化任务生产者：将「分块+Embedding+写 Redis」投递到 Redis Stream，由 {@link KnowledgeVectorizeStreamConsumer} 异步消费。
 * 对齐示例 {@code VectorizeStreamProducer}。
 */
@Service
public class KnowledgeVectorizeTaskService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeVectorizeTaskService.class);

    private final StringRedisTemplate redisTemplate;
    private final String streamKey;
    private final long streamMaxLen;

    public KnowledgeVectorizeTaskService(
            StringRedisTemplate redisTemplate,
            @Value("${knowledge.vectorize.stream-key:" + AsyncTaskStreamConstants.KB_VECTORIZE_STREAM_KEY + "}") String streamKey,
            @Value("${knowledge.vectorize.stream-maxlen:" + AsyncTaskStreamConstants.STREAM_MAX_LEN + "}") long streamMaxLen
    ) {
        this.redisTemplate = redisTemplate;
        this.streamKey = streamKey;
        this.streamMaxLen = Math.max(100, streamMaxLen);
    }

    /**
     * 向 Stream 投递一条向量化任务（仅传元数据，大文件从 MinIO 再读，避免 Stream 消息过大）。
     */
    public void enqueue(Long docId, Long userId, String filePath, String format, int retry) {
        if (docId == null || userId == null) {
            log.warn("知识库向量化入队跳过: docId 或 userId 为空");
            return;
        }
        Map<String, String> body = new HashMap<>();
        body.put(AsyncTaskStreamConstants.FIELD_KB_ID, String.valueOf(docId));
        body.put(AsyncTaskStreamConstants.FIELD_USER_ID, String.valueOf(userId));
        body.put(AsyncTaskStreamConstants.FIELD_FILE_PATH, filePath != null ? filePath : "");
        body.put(AsyncTaskStreamConstants.FIELD_FORMAT, format != null ? format : "");
        body.put(AsyncTaskStreamConstants.FIELD_RETRY, String.valueOf(Math.max(0, retry)));
        body.put(AsyncTaskStreamConstants.FIELD_RETRY_COUNT, String.valueOf(Math.max(0, retry)));

        MapRecord<String, String, String> record = StreamRecords.newRecord()
                .ofMap(body)
                .withStreamKey(streamKey);
        redisTemplate.opsForStream().add(record);
        try {
            redisTemplate.opsForStream().trim(streamKey, streamMaxLen, true);
        } catch (Exception ignored) {
        }
        log.info("知识库向量化任务已入队 stream={}, docId={}, userId={}, retry={}", streamKey, docId, userId, retry);
    }
}
