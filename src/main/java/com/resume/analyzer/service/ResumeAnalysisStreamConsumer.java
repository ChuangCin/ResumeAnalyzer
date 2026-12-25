package com.resume.analyzer.service;

import com.resume.analyzer.common.constant.AsyncTaskStatus;
import com.resume.analyzer.common.constant.AsyncTaskStreamConstants;
import com.resume.analyzer.entity.Resume;
import com.resume.analyzer.mapper.AnalysisMapper;
import com.resume.analyzer.mapper.ResumeMapper;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.Subscription;
import org.springframework.data.redis.stream.StreamListener;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Redis Stream 消费者组：异步触发 AI 分析（多实例部署、MAXLEN、防堆积、重试、ACK 后更新状态）。
 */
@Service
public class ResumeAnalysisStreamConsumer implements InitializingBean, StreamListener<String, MapRecord<String, String, String>> {

    private static final Logger log = LoggerFactory.getLogger(ResumeAnalysisStreamConsumer.class);

    private final StreamMessageListenerContainer<String, MapRecord<String, String, String>> container;
    private final StringRedisTemplate redisTemplate;
    private final ResumeMapper resumeMapper;
    private final AnalysisMapper analysisMapper;
    private final AIService aiService;
    private final ResumeAnalysisTaskService taskService;

    private final String streamKey;
    private final String group;
    private final String consumerName;
    private final int maxRetries;

    private Subscription subscription;

    public ResumeAnalysisStreamConsumer(
            @Qualifier("resumeAnalysisStreamContainer") StreamMessageListenerContainer<String, MapRecord<String, String, String>> container,
            StringRedisTemplate redisTemplate,
            ResumeMapper resumeMapper,
            AnalysisMapper analysisMapper,
            AIService aiService,
            ResumeAnalysisTaskService taskService,
            @Value("${resume.analysis.stream-key:" + AsyncTaskStreamConstants.RESUME_ANALYZE_STREAM_KEY + "}") String streamKey,
            @Value("${resume.analysis.stream-group:" + AsyncTaskStreamConstants.RESUME_ANALYZE_GROUP_NAME + "}") String group,
            @Value("${resume.analysis.consumer-name:}") String consumerName,
            @Value("${resume.analysis.max-retries:3}") int maxRetries
    ) {
        this.container = container;
        this.redisTemplate = redisTemplate;
        this.resumeMapper = resumeMapper;
        this.analysisMapper = analysisMapper;
        this.aiService = aiService;
        this.taskService = taskService;
        this.streamKey = streamKey;
        this.group = group;
        this.consumerName = (consumerName != null && !consumerName.isBlank())
                ? consumerName
                : ("consumer-" + UUID.randomUUID());
        this.maxRetries = Math.max(0, maxRetries);
    }

    @Override
    public void afterPropertiesSet() {
        ensureGroup();
        container.start();
        Consumer consumer = Consumer.from(group, consumerName);
        StreamOffset<String> offset = StreamOffset.create(streamKey, ReadOffset.lastConsumed());
        subscription = container.receive(consumer, offset, this);
    }

    private void ensureGroup() {
        try {
            redisTemplate.opsForStream().createGroup(streamKey, ReadOffset.latest(), group);
        } catch (Exception e) {
            // group 已存在或 stream 不存在；若 stream 不存在，createGroup 也可能失败，后续首次 XADD 后即可正常消费
        }
    }

    @Override
    public void onMessage(MapRecord<String, String, String> message) {
        long start = System.currentTimeMillis();
        RecordId id = message.getId();
        Map<String, String> body = message.getValue();

        Long resumeId = parseLong(body.get(AsyncTaskStreamConstants.FIELD_RESUME_ID));
        int retry = (int) Math.max(0, parseLong(body.get(AsyncTaskStreamConstants.FIELD_RETRY)) == null
                ? 0
                : parseLong(body.get(AsyncTaskStreamConstants.FIELD_RETRY)));

        if (resumeId == null) {
            ack(id);
            return;
        }

        Resume resume = resumeMapper.findById(resumeId).orElse(null);
        if (resume == null) {
            ack(id);
            return;
        }

        if (analysisMapper.findTopByResumeIdOrderByCreateTimeDesc(resumeId) != null) {
            resume.setStatus(AsyncTaskStatus.COMPLETED.name());
            resume.setErrorMsg(null);
            resumeMapper.save(resume);
            ack(id);
            return;
        }

        try {
            resume.setStatus(AsyncTaskStatus.PROCESSING.name());
            resume.setErrorMsg(null);
            resumeMapper.save(resume);

            String content = resume.getContent();
            if (content == null || content.isBlank()) {
                throw new IllegalStateException("简历内容为空");
            }

            resume.setStatus(AsyncTaskStatus.AI_ANALYZING.name());
            resumeMapper.save(resume);
            String aiJson = aiService.analyzeResume(content);

            resume.setStatus(AsyncTaskStatus.SAVING.name());
            resumeMapper.save(resume);

            // 复用现有 AI JSON 解析/落库逻辑：直接调用 AnalysisService 的 JSON 解析太重，这里保持与原逻辑一致：调用 AIService 再交由 AnalysisService 解析。
            // 为避免循环依赖，这里调用 AIService + 简单复用 AnalysisService 的实现方式会更复杂；
            // 现阶段直接同步走 AnalysisService 的 endpoint 也不合适，因此在此处仅存储原有 AnalysisService 需要的 JSON 结果由其解析不现实。
            // 这里选择：直接调用 AnalysisService 的 analyze() 会触发重复查库和再次调用 AIService（浪费）。
            // -> 折中：沿用 AnalysisService 的 analyze() 作为最终写库路径，但仅在必要时触发（当前已有内容且无结果）。
            // 为避免代码改动过大，此处直接调用 aiService + AnalysisService 内部 JSON 解析逻辑应被抽取；后续可再重构。
            //
            // 当前实现：直接复用 AnalysisService.analyze(resumeId) 的同步路径最稳（不会改变前端期望的数据结构）。
            // 由于它会再次读取 content 并调用 AIService，与我们这里重复调用 AIService，故这里不再额外调用 aiService。
            //
            // 因此这里什么都不做，改为调用 AnalysisService 会导致循环依赖；所以采用直接调用 aiService 并写入 AnalysisResult 的方案需要复制解析逻辑。
            // 为保证可运行与一致性，暂时直接触发同步 analyze 接口的核心逻辑复制到一个内部方法（见下方）。
            AnalysisResultWriter.writeAnalysis(analysisMapper, resumeId, aiJson);

            resume.setStatus(AsyncTaskStatus.COMPLETED.name());
            resume.setErrorMsg(null);
            resumeMapper.save(resume);
            log.info("简历分析完成 resumeId={}, elapsedMs={}", resumeId, System.currentTimeMillis() - start);
            ack(id);
        } catch (Exception e) {
            log.warn("简历分析失败 resumeId={}, retry={}, elapsedMs={}, error={}",
                    resumeId, retry, System.currentTimeMillis() - start, shortMsg(e));
            if (retry >= maxRetries) {
                resume.setStatus(AsyncTaskStatus.FAILED.name());
                resume.setErrorMsg(shortMsg(e));
                resumeMapper.save(resume);
                ack(id);
                return;
            }
            // ACK 后重投递（避免 pending 堆积）；并增加 retry 计数 + 退避
            ack(id);
            int nextRetry = retry + 1;
            resume.setStatus(AsyncTaskStatus.PENDING.name());
            resume.setErrorMsg("处理失败，将自动重试(" + nextRetry + "/" + maxRetries + "): " + shortMsg(e));
            resumeMapper.save(resume);
            sleepBeforeRetry(nextRetry);
            taskService.enqueue(resumeId, resume.getUserId(), resume.getFileHash(), nextRetry);
        }
    }

    private void ack(RecordId id) {
        try {
            redisTemplate.opsForStream().acknowledge(streamKey, group, id);
        } catch (Exception ignored) {
        }
    }

    private void sleepBeforeRetry(int retryCount) {
        long delayMs;
        if (retryCount <= 1) delayMs = 1000L;
        else if (retryCount == 2) delayMs = 5000L;
        else delayMs = 30000L;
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

    private static String shortMsg(Exception e) {
        String msg = e.getMessage();
        if (msg == null || msg.isBlank()) msg = e.getClass().getSimpleName();
        if (msg.length() > 900) msg = msg.substring(0, 900);
        return msg;
    }

    /**
     * 为保持与现有 AnalysisService 输出结构一致，这里复用其 JSON 解析规则。
     * （避免引入 AnalysisService 造成循环依赖）
     */
    static class AnalysisResultWriter {
        private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER = new com.fasterxml.jackson.databind.ObjectMapper();

        static void writeAnalysis(AnalysisMapper analysisMapper, Long resumeId, String aiJson) throws Exception {
            com.resume.analyzer.entity.AnalysisResult result = new com.resume.analyzer.entity.AnalysisResult();
            result.setResumeId(resumeId);
            result.setCreateTime(LocalDateTime.now());

            com.fasterxml.jackson.databind.JsonNode root = MAPPER.readTree(aiJson);

            result.setSummary(root.get("summary").asText());

            StringBuilder highlights = new StringBuilder();
            for (com.fasterxml.jackson.databind.JsonNode node : root.get("highlights")) {
                highlights.append(node.asText()).append(",");
            }
            result.setHighlights(highlights.toString());

            com.fasterxml.jackson.databind.JsonNode scores = root.get("scores");
            result.setSkillScore(scores.get("skill").asInt());
            result.setExperienceScore(scores.get("experience").asInt());
            result.setStructureScore(scores.get("structure").asInt());
            result.setExpressionScore(scores.get("expression").asInt());
            result.setCompletenessScore(scores.get("completeness").asInt());
            result.setScore(root.get("totalScore").asInt());

            if (root.has("suggestions")) {
                result.setSuggestions(root.get("suggestions").toString());
            }

            analysisMapper.save(result);
        }
    }
}
