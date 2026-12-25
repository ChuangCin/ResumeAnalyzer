package com.resume.analyzer.controller;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.entity.Resume;
import com.resume.analyzer.entity.User;
import com.resume.analyzer.mapper.AnalysisMapper;
import com.resume.analyzer.mapper.ResumeMapper;
import com.resume.analyzer.mapper.UserMapper;
import com.resume.analyzer.service.AdminService;
import com.resume.analyzer.service.MinioService;
import com.resume.analyzer.service.ResumeApplyService;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/resume/admin")
public class ResumeAdminController {

    private final ResumeMapper resumeMapper;
    private final UserMapper userMapper;
    private final AnalysisMapper analysisMapper;
    private final AdminService adminService;
    private final ResumeApplyService resumeApplyService;
    private final MinioService minioService;

    public ResumeAdminController(ResumeMapper resumeMapper, UserMapper userMapper, AnalysisMapper analysisMapper, AdminService adminService, ResumeApplyService resumeApplyService, MinioService minioService) {
        this.resumeMapper = resumeMapper;
        this.userMapper = userMapper;
        this.analysisMapper = analysisMapper;
        this.adminService = adminService;
        this.resumeApplyService = resumeApplyService;
        this.minioService = minioService;
    }

    @GetMapping("/{id}/preview-url")
    public Result<Map<String, Object>> getPreviewUrl(@PathVariable Long id, @RequestParam Long adminId) {
        User admin = userMapper.findById(adminId).orElse(null);
        if (admin == null) return Result.error("请先登录");
        String role = admin.getRole() == null ? "user" : admin.getRole().trim().toLowerCase();
        if (!("enterprise_admin".equals(role) || "admin".equals(role) || "system_admin".equals(role))) {
            return Result.error("无权访问该简历");
        }
        Resume r = resumeMapper.findById(id).orElse(null);
        if (r == null) return Result.error("简历不存在");
        boolean allowed = "system_admin".equals(role) || "admin".equals(role);
        if (!allowed) {
            List<Long> ownedJobIds = adminService.listOwnedJobIds(adminId);
            allowed = resumeApplyService.listForAdmin(adminId).getData().stream().anyMatch(m -> id.equals(m.getResumeId()));
            if (!allowed && !ownedJobIds.isEmpty()) {
                allowed = analysisMapper.findByResumeId(id).stream()
                        .anyMatch(a -> a.getJobId() != null && ownedJobIds.contains(a.getJobId()));
            }
        }
        if (!allowed) return Result.error("无权访问该简历");
        String filePath = r.getFilePath();
        String previewUrl = null;
        if (filePath != null && filePath.startsWith("resume/")) {
            previewUrl = minioService.getPresignedUrl(filePath, 600);
        } else if (r.getFileUrl() != null && !r.getFileUrl().isBlank()) {
            previewUrl = r.getFileUrl();
        }
        if (previewUrl == null || previewUrl.isBlank()) return Result.error("当前简历暂无可预览链接");
        Map<String, Object> out = new HashMap<>();
        out.put("resumeId", r.getId());
        out.put("fileName", r.getFileName());
        out.put("previewUrl", previewUrl);
        return Result.success(out);
    }
}
