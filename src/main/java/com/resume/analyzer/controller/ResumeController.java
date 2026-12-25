package com.resume.analyzer.controller;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.dto.ResumeListItemDTO;
import com.resume.analyzer.entity.Resume;
import com.resume.analyzer.mapper.ResumeMapper;
import com.resume.analyzer.service.MinioService;
import com.resume.analyzer.service.ResumeService;
import com.resume.analyzer.service.ResumeUploadService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/resume")
public class ResumeController {

    private final ResumeService resumeService;
    private final ResumeUploadService resumeUploadService;
    private final ResumeMapper resumeMapper;
    private final MinioService minioService;

    public ResumeController(
            ResumeService resumeService,
            ResumeUploadService resumeUploadService,
            ResumeMapper resumeMapper,
            MinioService minioService
    ) {
        this.resumeService = resumeService;
        this.resumeUploadService = resumeUploadService;
        this.resumeMapper = resumeMapper;
        this.minioService = minioService;
    }

    @GetMapping("/list/page")
    public Result<Map<String, Object>> listPage(
            @RequestParam("userId") Long userId,
            @RequestParam(value = "page", defaultValue = "1") Integer page,
            @RequestParam(value = "size", defaultValue = "10") Integer size
    ) {
        return Result.success(resumeService.listByUserIdPage(userId, page, size));
    }

    @PostMapping("/upload")
    public Result<?> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam("userId") Long userId
    ) {
        try {
            return resumeUploadService.upload(file, userId);
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            if (msg.contains("Connection") || msg.contains("MinIO") || msg.contains("bucket")) {
                msg = "文件存储服务异常，请确认 MinIO 已启动且配置正确（endpoint、accessKey、secretKey、bucketName）。" + " 详情: " + msg;
            }
            return Result.error(msg);
        }
    }

    @GetMapping("/list")
    public Result<List<ResumeListItemDTO>> list(@RequestParam("userId") Long userId) {
        return Result.success(resumeService.listByUserId(userId));
    }

    /** 获取简历基本信息（用于前端展示真实文件名等） */
    @GetMapping("/{id}")
    public Result<?> get(@PathVariable Long id, @RequestParam Long userId) {
        Resume r = resumeMapper.findById(id).orElse(null);
        if (r == null) return Result.error("简历不存在");
        if (r.getUserId() == null || !r.getUserId().equals(userId)) return Result.error("无权访问该简历");
        return Result.success(r);
    }

    /** 获取当前用户简历预览链接（私有 MinIO 桶使用预签名 URL） */
    @GetMapping("/{id}/preview-url")
    public Result<Map<String, Object>> getPreviewUrl(@PathVariable Long id, @RequestParam Long userId) {
        Resume r = resumeMapper.findById(id).orElse(null);
        if (r == null) return Result.error("简历不存在");
        if (r.getUserId() == null || !r.getUserId().equals(userId)) return Result.error("无权访问该简历");

        String filePath = r.getFilePath();
        String fileUrl = r.getFileUrl();
        String previewUrl = null;
        // MinIO 对象键使用短期预签名，避免 AccessDenied
        if (filePath != null && filePath.startsWith("resume/")) {
            previewUrl = minioService.getPresignedUrl(filePath, 600);
        } else if (fileUrl != null && !fileUrl.isBlank()) {
            previewUrl = fileUrl;
        }
        if (previewUrl == null || previewUrl.isBlank()) return Result.error("当前简历暂无可预览链接");

        Map<String, Object> out = new java.util.HashMap<>();
        out.put("resumeId", r.getId());
        out.put("fileName", r.getFileName());
        out.put("previewUrl", previewUrl);
        return Result.success(out);
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id, @RequestParam Long userId) {
        return resumeService.deleteResume(id, userId);
    }
}