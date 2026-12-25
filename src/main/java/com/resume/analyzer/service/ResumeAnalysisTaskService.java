package com.resume.analyzer.service;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.common.constant.AsyncTaskStatus;
import com.resume.analyzer.common.constant.AsyncTaskStreamConstants;
import com.resume.analyzer.entity.Resume;
import com.resume.analyzer.mapper.AnalysisMapper;
import com.resume.analyzer.mapper.ResumeMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

@Service
public class ResumeAnalysisTaskService {

    private final ResumeMapper resumeMapper;
    private final AnalysisMapper analysisMapper;
    private final StringRedisTemplate redisTemplate;

    private final String streamKey;
    private final long streamMaxLen;

    public ResumeAnalysisTaskService(
            ResumeMapper resumeMapper,
            AnalysisMapper analysisMapper,
            StringRedisTemplate redisTemplate,
            @Value("${resume.analysis.stream-key:" + AsyncTaskStreamConstants.RESUME_ANALYZE_STREAM_KEY + "}") String streamKey,
            @Value("${resume.analysis.stream-maxlen:" + AsyncTaskStreamConstants.STREAM_MAX_LEN + "}") long streamMaxLen
    ) {
        this.resumeMapper = resumeMapper;
        this.analysisMapper = analysisMapper;
        this.redisTemplate = redisTemplate;
        this.streamKey = streamKey;
        this.streamMaxLen = Math.max(100, streamMaxLen);
    }

    public void enqueue(Long resumeId, Long userId, String sha256, int retry) {
        if (resumeId == null) return;
        Map<String, String> body = new HashMap<>();
        body.put(AsyncTaskStreamConstants.FIELD_RESUME_ID, String.valueOf(resumeId));
        if (userId != null) body.put(AsyncTaskStreamConstants.FIELD_USER_ID, String.valueOf(userId));
        if (sha256 != null && !sha256.isBlank()) body.put(AsyncTaskStreamConstants.FIELD_SHA256, sha256);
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
    }

    public Map<String, Object> getTaskStatus(Long resumeId, Long userId) {
        Resume resume = resumeMapper.findById(resumeId).orElse(null);
        if (resume == null) throw new IllegalArgumentException("简历不存在");
        if (userId != null && (resume.getUserId() == null || !resume.getUserId().equals(userId))) {
            throw new IllegalArgumentException("无权访问该任务");
        }
        boolean hasResult = analysisMapper.findTopByResumeIdOrderByCreateTimeDesc(resumeId) != null;
        String normalized = normalizeStatus(resume.getStatus(), hasResult);
        Map<String, Object> out = new HashMap<>();
        out.put("resumeId", resumeId);
        out.put("status", normalized);
        out.put("stage", stageOf(normalized));
        out.put("stageText", stageTextOf(normalized));
        out.put("progress", progressOf(normalized));
        out.put("hasResult", hasResult);
        out.put("errorMsg", resume.getErrorMsg());
        return out;
    }

    public Result<?> retry(Long resumeId, Long userId) {
        Resume resume = resumeMapper.findById(resumeId).orElse(null);
        if (resume == null) return Result.error("简历不存在");
        if (resume.getUserId() == null || !resume.getUserId().equals(userId)) return Result.error("无权访问该任务");
        String normalized = normalizeStatus(resume.getStatus(), analysisMapper.findTopByResumeIdOrderByCreateTimeDesc(resumeId) != null);
        if (!AsyncTaskStatus.FAILED.name().equals(normalized)) {
            return Result.error("当前任务不是失败状态，无法重试");
        }
        resume.setStatus(AsyncTaskStatus.PENDING.name());
        resume.setErrorMsg(null);
        resumeMapper.save(resume);
        enqueue(resume.getId(), resume.getUserId(), resume.getFileHash(), 0);
        return Result.success("已加入重试队列");
    }

    private static String normalizeStatus(String raw, boolean hasResult) {
        if (raw == null || raw.isBlank()) {
            return hasResult ? AsyncTaskStatus.COMPLETED.name() : AsyncTaskStatus.PENDING.name();
        }
        String s = raw.trim().toUpperCase();
        return switch (s) {
            case "ANALYZING" -> AsyncTaskStatus.AI_ANALYZING.name();
            case "ANALYZED" -> AsyncTaskStatus.COMPLETED.name();
            case "PARSED", "UPLOADED", "PENDING" -> AsyncTaskStatus.PENDING.name();
            case "PROCESSING", "AI_ANALYZING", "SAVING", "COMPLETED", "FAILED" -> s;
            default -> hasResult ? AsyncTaskStatus.COMPLETED.name() : AsyncTaskStatus.PENDING.name();
        };
    }

    private static String stageOf(String status) {
        return switch (status) {
            case "PENDING" -> "queued";
            case "PROCESSING" -> "preparing";
            case "AI_ANALYZING" -> "ai_analyzing";
            case "SAVING" -> "saving";
            case "COMPLETED" -> "completed";
            case "FAILED" -> "failed";
            default -> "queued";
        };
    }

    private static String stageTextOf(String status) {
        return switch (status) {
            case "PENDING" -> "排队中";
            case "PROCESSING" -> "准备分析";
            case "AI_ANALYZING" -> "AI 分析中";
            case "SAVING" -> "保存分析结果";
            case "COMPLETED" -> "分析完成";
            case "FAILED" -> "分析失败";
            default -> "排队中";
        };
    }

    private static int progressOf(String status) {
        return switch (status) {
            case "PENDING" -> 15;
            case "PROCESSING" -> 30;
            case "AI_ANALYZING" -> 65;
            case "SAVING" -> 90;
            case "COMPLETED" -> 100;
            case "FAILED" -> 100;
            default -> 10;
        };
    }
}
