package com.resume.analyzer.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.resume.analyzer.common.Result;
import com.resume.analyzer.entity.Job;
import com.resume.analyzer.entity.MatchResult;
import com.resume.analyzer.mapper.JobMapper;
import com.resume.analyzer.service.MatchService;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/match")
public class MatchController {

    private static final int TOP_MATCH_LIMIT = 10;

    private final MatchService matchService;
    private final JobMapper jobMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private static final Pattern JSON_BLOCK = Pattern.compile("\\{[\\s\\S]*}");
    private static final ConcurrentHashMap<String, MatchTaskState> MATCH_TASKS = new ConcurrentHashMap<>();

    public MatchController(MatchService matchService, JobMapper jobMapper) {
        this.matchService = matchService;
        this.jobMapper = jobMapper;
    }

    @PostMapping
    public MatchResult match(
            @RequestParam Long resumeId,
            @RequestParam Long jobId
    ) {
        return matchService.match(resumeId, jobId);
    }

    /** 一键匹配：提交后台任务，前端轮询状态，完成后一次性读取排序后的 Top10。 */
    @PostMapping("/resume/{resumeId}/run")
    public Result<Map<String, Object>> runMatchForResume(
            @PathVariable Long resumeId,
            @RequestParam(required = false) Integer expectedSalary,
            @RequestParam(required = false) String preferredCity,
            @RequestParam(required = false) String salaryPriority,
            @RequestParam(required = false) String cityPriority
    ) {
        String taskKey = taskKey(resumeId, expectedSalary, preferredCity, salaryPriority, cityPriority);
        MatchTaskState existing = MATCH_TASKS.get(taskKey);
        if (existing != null && existing.running) {
            return Result.success(existing.toMap(taskKey));
        }

        MatchTaskState state = MatchTaskState.running();
        MATCH_TASKS.put(taskKey, state);
        CompletableFuture.runAsync(() -> {
            try {
                List<MatchResult> results = matchService.runMatchForResume(resumeId, expectedSalary, preferredCity, salaryPriority, cityPriority);
                state.complete(Math.min(TOP_MATCH_LIMIT, results.size()));
            } catch (Exception e) {
                state.fail(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            }
        });
        return Result.success(state.toMap(taskKey));
    }

    @GetMapping("/resume/{resumeId}/run-status")
    public Result<Map<String, Object>> getRunStatus(
            @PathVariable Long resumeId,
            @RequestParam(required = false) Integer expectedSalary,
            @RequestParam(required = false) String preferredCity,
            @RequestParam(required = false) String salaryPriority,
            @RequestParam(required = false) String cityPriority
    ) {
        String taskKey = taskKey(resumeId, expectedSalary, preferredCity, salaryPriority, cityPriority);
        MatchTaskState state = MATCH_TASKS.get(taskKey);
        if (state == null) {
            MatchTaskState idle = MatchTaskState.idle();
            return Result.success(idle.toMap(taskKey));
        }
        return Result.success(state.toMap(taskKey));
    }

    @GetMapping("/resume/{resumeId}")
    public Result<List<Map<String, Object>>> getByResumeId(@PathVariable Long resumeId) {
        List<MatchResult> list = matchService.getByResumeId(resumeId);
        List<Map<String, Object>> out = new ArrayList<>();
        Map<Long, Job> jobMap = new HashMap<>();
        for (Job j : jobMapper.findAll()) {
            if (j.getId() != null) {
                jobMap.put(j.getId(), j);
            }
        }
        // 同一简历+同一岗位只保留最新一条，避免重复展示
        java.util.Set<Long> seenJobIds = new java.util.HashSet<>();
        for (MatchResult mr : list) {
            Long jobId = mr.getJobId();
            if (jobId != null && seenJobIds.contains(jobId)) {
                continue;
            }
            Map<String, Object> item = new HashMap<>();
            item.put("id", mr.getId());
            item.put("jobId", jobId);
            item.put("createTime", mr.getCreateTime());
            Job dbJob = jobMap.get(jobId);
            String dbJobName = dbJob != null ? dbJob.getJobName() : null;
            item.put("jobCity", dbJob != null ? dbJob.getCity() : null);
            item.put("salaryMin", dbJob != null ? dbJob.getSalaryMin() : null);
            item.put("salaryMax", dbJob != null ? dbJob.getSalaryMax() : null);
            item.put("expectedSalary", mr.getExpectedSalary());
            item.put("preferredCity", mr.getPreferredCity());
            item.put("salaryPriority", mr.getSalaryPriority());
            item.put("cityPriority", mr.getCityPriority());
            item.put("salaryMatchScore", mr.getSalaryMatchScore());
            item.put("cityMatchScore", mr.getCityMatchScore());
            item.put("finalScore", mr.getFinalScore());
            item.put("vectorSimilarity", mr.getVectorSimilarity());
            item.put("skillMatchScore", mr.getSkillMatchScore());
            item.put("hardRequirementScore", mr.getHardRequirementScore());
            item.put("candidateScore", mr.getCandidateScore());
            if (mr.getReport() != null && !mr.getReport().isBlank()) {
                try {
                    JsonNode root = parseReportJson(mr.getReport());
                    // 强制以数据库岗位名为准，避免 AI 生成不存在岗位
                    item.put("jobName", (dbJobName != null && !dbJobName.isBlank()) ? dbJobName : "岗位");
                    item.put("matchScore", root.has("matchScore") ? root.get("matchScore").asInt() : 0);
                    item.put("advantages", root.has("advantages") ? objectMapper.convertValue(root.get("advantages"), List.class) : List.of());
                    item.put("disadvantages", root.has("disadvantages") ? objectMapper.convertValue(root.get("disadvantages"), List.class) : List.of());
                    item.put("suggestions", root.has("suggestions") ? objectMapper.convertValue(root.get("suggestions"), List.class) : List.of());
                } catch (Exception e) {
                    item.put("jobName", "岗位");
                    item.put("matchScore", 0);
                    item.put("advantages", List.of());
                    item.put("disadvantages", List.of());
                    item.put("suggestions", List.of());
                }
            } else {
                item.put("jobName", (dbJobName != null && !dbJobName.isBlank()) ? dbJobName : "岗位");
                item.put("matchScore", 0);
                item.put("advantages", List.of());
                item.put("disadvantages", List.of());
                item.put("suggestions", List.of());
            }
            int confidence = scoreOf(item);
            item.put("confidenceScore", confidence);
            item.put("confidenceLevel", confidenceLevel(confidence));
            item.put("confidenceText", confidenceText(confidence));
            out.add(item);
            if (jobId != null) {
                seenJobIds.add(jobId);
            }
        }
        out.sort((a, b) -> Integer.compare(scoreOf(b), scoreOf(a)));
        if (out.size() > TOP_MATCH_LIMIT) {
            out = new ArrayList<>(out.subList(0, TOP_MATCH_LIMIT));
        }
        return Result.success(out);
    }

    private static int scoreOf(Map<String, Object> item) {
        Object finalScore = item.get("finalScore");
        if (finalScore instanceof Number n) return clampScore(n.intValue());
        Object matchScore = item.get("matchScore");
        if (matchScore instanceof Number n) return clampScore(n.intValue());
        return 0;
    }

    private static int clampScore(int score) {
        return Math.max(0, Math.min(100, score));
    }

    private static String confidenceLevel(int score) {
        if (score >= 85) return "high";
        if (score >= 70) return "medium";
        if (score >= 55) return "low";
        return "weak";
    }

    private static String confidenceText(int score) {
        if (score >= 85) return "高信心推荐";
        if (score >= 70) return "较高信心";
        if (score >= 55) return "可作为备选";
        return "谨慎参考";
    }

    /**
     * 容错解析 AI 返回：支持纯 JSON、```json 代码块，或前后带说明文字的 JSON。
     */
    private JsonNode parseReportJson(String report) throws Exception {
        String raw = report == null ? "" : report.trim();
        if (raw.startsWith("```")) {
            raw = raw.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "").trim();
        }
        try {
            return objectMapper.readTree(raw);
        } catch (Exception ignored) {
            Matcher m = JSON_BLOCK.matcher(raw);
            if (m.find()) {
                return objectMapper.readTree(m.group());
            }
            throw ignored;
        }
    }

    private static String taskKey(Long resumeId, Integer expectedSalary, String preferredCity, String salaryPriority, String cityPriority) {
        return resumeId + ":" + (expectedSalary == null ? "" : expectedSalary) + ":" +
                (preferredCity == null ? "" : preferredCity.trim()) + ":" +
                (salaryPriority == null ? "" : salaryPriority.trim()) + ":" +
                (cityPriority == null ? "" : cityPriority.trim());
    }

    private static class MatchTaskState {
        volatile boolean running;
        volatile boolean completed;
        volatile boolean failed;
        volatile int resultCount;
        volatile String error;
        final long startedAt = System.currentTimeMillis();
        volatile long finishedAt;

        static MatchTaskState running() {
            MatchTaskState state = new MatchTaskState();
            state.running = true;
            return state;
        }

        static MatchTaskState idle() {
            MatchTaskState state = new MatchTaskState();
            state.running = false;
            state.completed = true;
            return state;
        }

        void complete(int resultCount) {
            this.resultCount = resultCount;
            this.running = false;
            this.completed = true;
            this.finishedAt = System.currentTimeMillis();
        }

        void fail(String error) {
            this.error = error;
            this.running = false;
            this.failed = true;
            this.finishedAt = System.currentTimeMillis();
        }

        Map<String, Object> toMap(String taskKey) {
            Map<String, Object> map = new HashMap<>();
            map.put("taskKey", taskKey);
            map.put("running", running);
            map.put("completed", completed);
            map.put("failed", failed);
            map.put("resultCount", resultCount);
            map.put("error", error);
            map.put("startedAt", startedAt);
            map.put("finishedAt", finishedAt);
            return map;
        }
    }
}
