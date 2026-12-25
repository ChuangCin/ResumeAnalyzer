package com.resume.analyzer.controller;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.dto.ApplyResumeDTO;
import com.resume.analyzer.entity.Message;
import com.resume.analyzer.service.ResumeApplyService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/resume-apply")
public class ResumeApplyController {

    private final ResumeApplyService resumeApplyService;

    public ResumeApplyController(ResumeApplyService resumeApplyService) {
        this.resumeApplyService = resumeApplyService;
    }

    @PostMapping
    public Result<Message> apply(@RequestParam Long userId, @RequestBody ApplyResumeDTO dto) {
        return resumeApplyService.apply(userId, dto);
    }

    @GetMapping("/admin")
    public Result<List<Message>> listForAdmin(@RequestParam Long adminId) {
        return resumeApplyService.listForAdmin(adminId);
    }

    @GetMapping("/admin/page")
    public Result<Map<String, Object>> pageForAdmin(@RequestParam Long adminId, @RequestParam(defaultValue = "1") long page, @RequestParam(defaultValue = "10") long size) {
        return resumeApplyService.pageForAdmin(adminId, page, size);
    }

    @GetMapping("/{resumeId}")
    public Result<List<Message>> listByResume(@PathVariable Long resumeId, @RequestParam Long userId) {
        return resumeApplyService.listByResume(resumeId, userId);
    }
}
