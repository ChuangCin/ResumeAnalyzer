package com.resume.analyzer.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.resume.analyzer.common.Result;
import com.resume.analyzer.entity.AnalysisResult;
import com.resume.analyzer.service.AnalysisService;
import com.resume.analyzer.service.ResumeAnalysisTaskService;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/analysis")
public class AnalysisController {

    private final AnalysisService analysisService;
    private final ResumeAnalysisTaskService analysisTaskService;

    public AnalysisController(AnalysisService analysisService, ResumeAnalysisTaskService analysisTaskService) {
        this.analysisService = analysisService;
        this.analysisTaskService = analysisTaskService;
    }

    @PostMapping("/{resumeId}")
    public Result<AnalysisResult> analyze(@PathVariable Long resumeId, @RequestParam(required = false) Long jobId) {
        return analysisService.analyze(resumeId, jobId);
    }

    /** 前端轮询任务状态：PENDING / PROCESSING / COMPLETED / FAILED */
    @GetMapping("/task/{resumeId}")
    public Result<Map<String, Object>> taskStatus(@PathVariable Long resumeId, @RequestParam(required = false) Long userId) {
        try {
            return Result.success(analysisTaskService.getTaskStatus(resumeId, userId));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    /** 手动重试失败任务 */
    @PostMapping("/task/{resumeId}/retry")
    public Result<?> retryTask(@PathVariable Long resumeId, @RequestParam Long userId) {
        return analysisTaskService.retry(resumeId, userId);
    }

    @GetMapping("/resume/{id}")
    public Result<?> getByResumeId(@PathVariable Long id) {

        List<AnalysisResult> list = analysisService.getByResumeId(id);

        if (list.isEmpty()) {
            return Result.error("没有分析结果");
        }

        AnalysisResult result = list.get(list.size() - 1);
        Map<String, Object> map = new HashMap<>();

        map.put("summary", result.getSummary());
        map.put("highlights", result.getHighlights());
        map.put("score", result.getScore());
        map.put("createTime", result.getCreateTime());

        map.put("skillScore", result.getSkillScore());
        map.put("experienceScore", result.getExperienceScore());
        map.put("structureScore", result.getStructureScore());
        map.put("expressionScore", result.getExpressionScore());
        map.put("completenessScore", result.getCompletenessScore());

        try {
            ObjectMapper mapper = new ObjectMapper();
            JsonNode suggestionJson = mapper.readTree(result.getSuggestions());
            map.put("suggestions", suggestionJson);
        } catch (Exception e) {
            map.put("suggestions", null);
        }

        return Result.success(map);
    }
}