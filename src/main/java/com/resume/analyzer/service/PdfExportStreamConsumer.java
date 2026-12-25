package com.resume.analyzer.service;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamListener;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

@Service
public class PdfExportStreamConsumer implements InitializingBean, StreamListener<String, MapRecord<String, String, String>> {

    private final StreamMessageListenerContainer<String, MapRecord<String, String, String>> container;
    private final StringRedisTemplate redisTemplate;
    private final PdfExportService pdfExportService;

    private final String streamKey;
    private final String group;
    private final String consumerName;
    private final int maxRetries;

    public PdfExportStreamConsumer(
            @Qualifier("resumeAnalysisStreamContainer") StreamMessageListenerContainer<String, MapRecord<String, String, String>> container,
            StringRedisTemplate redisTemplate,
            PdfExportService pdfExportService,
            @Value("${pdf.export.stream-key:pdf:export}") String streamKey,
            @Value("${pdf.export.stream-group:pdf-export-group}") String group,
            @Value("${pdf.export.consumer-name:}") String consumerName,
            @Value("${pdf.export.max-retries:2}") int maxRetries
    ) {
        this.container = container;
        this.redisTemplate = redisTemplate;
        this.pdfExportService = pdfExportService;
        this.streamKey = streamKey;
        this.group = group;
        this.consumerName = (consumerName != null && !consumerName.isBlank()) ? consumerName : ("pdf-consumer-" + UUID.randomUUID());
        this.maxRetries = Math.max(0, maxRetries);
    }

    @Override
    public void afterPropertiesSet() {
        ensureGroup();
        container.start();
        Consumer consumer = Consumer.from(group, consumerName);
        StreamOffset<String> offset = StreamOffset.create(streamKey, ReadOffset.lastConsumed());
        container.receive(consumer, offset, this);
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

        String taskId = body.get("taskId");
        Long resumeId = parseLong(body.get("resumeId"));
        Long userId = parseLong(body.get("userId"));
        int retry = (int) Math.max(0, parseLong(body.get("retry")) == null ? 0 : parseLong(body.get("retry")));

        if (taskId == null || taskId.isBlank() || resumeId == null) {
            ack(id);
            return;
        }

        try {
            pdfExportService.setTaskRunning(taskId);
            // 从 task meta 中取雷达图 dataURL
            Object radar = redisTemplate.opsForHash().get("pdf:task:" + taskId, "radarImageDataUrl");
            String radarImageDataUrl = radar instanceof String ? (String) radar : null;
            byte[] bytes = pdfExportService.renderResumeAnalysisPdfBytes(resumeId, radarImageDataUrl);
            String objectKey = "pdf/" + (userId != null ? userId : "public") + "/resume_" + resumeId + "_" + taskId + ".pdf";
            pdfExportService.uploadPdfToMinio(bytes, objectKey);
            pdfExportService.setTaskDone(taskId, objectKey);
            ack(id);
        } catch (Exception e) {
            if (retry >= maxRetries) {
                pdfExportService.setTaskFailed(taskId, shortMsg(e));
                ack(id);
                return;
            }
            ack(id);
            requeue(taskId, resumeId, userId, retry + 1);
        }
    }

    private void ack(RecordId id) {
        try {
            redisTemplate.opsForStream().acknowledge(streamKey, group, id);
        } catch (Exception ignored) {
        }
    }

    private void requeue(String taskId, Long resumeId, Long userId, int retry) {
        try {
            java.util.Map<String, String> body = new java.util.HashMap<>();
            body.put("taskId", taskId);
            body.put("resumeId", String.valueOf(resumeId));
            if (userId != null) body.put("userId", String.valueOf(userId));
            body.put("retry", String.valueOf(retry));
            redisTemplate.opsForStream().add(StreamRecords.newRecord().ofMap(body).withStreamKey(streamKey));
        } catch (Exception ignored) {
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
}

