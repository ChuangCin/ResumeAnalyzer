package com.resume.analyzer.service;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.common.constant.AsyncTaskStatus;
import com.resume.analyzer.entity.Resume;
import com.resume.analyzer.mapper.ResumeMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.Locale;

@Service
public class ResumeUploadService {

    private static final int MIN_TEXT_CHARS = 30;

    private final ResumeMapper resumeMapper;
    private final MinioService minioService;
    private final FileHashService fileHashService;
    private final ResumeParseService resumeParseService;
    private final ResumeAnalysisTaskService analysisTaskService;

    private final long maxBytes;

    public ResumeUploadService(
            ResumeMapper resumeMapper,
            MinioService minioService,
            FileHashService fileHashService,
            ResumeParseService resumeParseService,
            ResumeAnalysisTaskService analysisTaskService,
            @Value("${resume.upload.max-bytes:10485760}") long maxBytes
    ) {
        this.resumeMapper = resumeMapper;
        this.minioService = minioService;
        this.fileHashService = fileHashService;
        this.resumeParseService = resumeParseService;
        this.analysisTaskService = analysisTaskService;
        this.maxBytes = Math.max(1, maxBytes);
    }

    public Result<?> upload(MultipartFile file, Long userId) {
        if (userId == null) return Result.error("userId 不能为空");
        if (file == null || file.isEmpty()) return Result.error("请先选择要上传的简历文件");

        String originalName = file.getOriginalFilename();
        String safeName = sanitizeFileName(originalName != null ? originalName : "resume");
        String contentType = file.getContentType();

        final byte[] fileBytes;
        try (InputStream is = file.getInputStream()) {
            fileBytes = is.readAllBytes();
        } catch (Exception e) {
            return Result.error("读取文件失败: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }

        int len = fileBytes.length;
        if (len <= 0) return Result.error("文件大小非法");
        if (len > maxBytes) return Result.error("文件过大，最大允许 " + (maxBytes / 1024 / 1024) + "MB");

        String sha256;
        try {
            sha256 = fileHashService.sha256Hex(fileBytes);
        } catch (Exception e) {
            return Result.error("计算文件Hash失败: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }

        Resume existed = resumeMapper.findTopByUserIdAndFileHashOrderByUploadTimeDesc(userId, sha256);
        // 同文件去重：仅当已有「可分析正文」且状态正常时才直接返回，否则用本次字节流重新解析并更新原记录（修复历史空正文/FAILED 卡死）
        if (existed != null && shouldReuseCachedResume(existed)) {
            return Result.success(existed);
        }

        String objectKey = "resume/" + userId + "/" + sha256 + "_" + safeName;
        String fileUrl;
        try {
            fileUrl = minioService.uploadStream(new ByteArrayInputStream(fileBytes), len, contentType, objectKey);
        } catch (Exception e) {
            return Result.error("文件存储失败（MinIO）: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }

        String cleaned;
        try {
            cleaned = resumeParseService.parseAndClean(fileBytes, safeName, contentType);
        } catch (RuntimeException e) {
            String msg = e.getMessage() != null ? e.getMessage() : "解析失败";
            if (isLikelyPdf(safeName, contentType) && msg.contains("Empty")) {
                msg = "解析到的文本过少，请确保文件不是扫描版 PDF（图片型 PDF）。";
            }
            Resume r = fillBaseFields(existed, userId, safeName, objectKey, fileUrl, sha256, contentType);
            r.setStatus("FAILED");
            r.setErrorMsg(msg);
            r.setContent(null);
            resumeMapper.save(r);
            return Result.error(msg);
        } catch (Exception e) {
            return Result.error("解析失败: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }

        if (cleaned == null) cleaned = "";
        boolean likelyPdf = isLikelyPdf(safeName, contentType);
        if (cleaned.length() < MIN_TEXT_CHARS) {
            String msg = likelyPdf
                    ? "解析到的文本过少，请确保文件不是扫描版 PDF（图片型 PDF），或尝试导出为「文字可选中」的 PDF。"
                    : "解析到的文本过少，请检查文件是否损坏，或尝试另存为 Word/PDF 后重新上传。";
            Resume r = fillBaseFields(existed, userId, safeName, objectKey, fileUrl, sha256, contentType);
            r.setStatus("FAILED");
            r.setErrorMsg(msg);
            r.setContent(null);
            resumeMapper.save(r);
            return Result.error(msg);
        }

        Resume r = fillBaseFields(existed, userId, safeName, objectKey, fileUrl, sha256, contentType);
        r.setStatus(AsyncTaskStatus.PENDING.name());
        r.setErrorMsg(null);
        r.setContent(cleaned);
        resumeMapper.save(r);

        analysisTaskService.enqueue(r.getId(), userId, sha256, 0);
        return Result.success(r);
    }

    private static Resume fillBaseFields(Resume existed, Long userId, String safeName, String objectKey,
                                        String fileUrl, String sha256, String contentType) {
        Resume r = existed != null ? existed : new Resume();
        r.setUserId(userId);
        r.setFileName(safeName);
        r.setFilePath(objectKey);
        r.setFileUrl(fileUrl);
        r.setUploadTime(LocalDateTime.now());
        r.setFileHash(sha256);
        r.setContentType(contentType);
        return r;
    }

    /**
     * 仅当库中已有足够正文且处于已解析/分析流程中时才短路，避免重复扣费与重复分析；
     * FAILED、正文过短、历史空 content 的记录必须重新走解析。
     */
    private static boolean shouldReuseCachedResume(Resume r) {
        String c = r.getContent();
        if (c == null || c.trim().length() < MIN_TEXT_CHARS) {
            return false;
        }
        String st = r.getStatus();
        if (st == null) {
            return false;
        }
        return switch (st.toUpperCase(Locale.ROOT)) {
            case "PENDING", "PROCESSING", "COMPLETED", "ANALYZING", "ANALYZED" -> true;
            default -> false;
        };
    }

    private static boolean isLikelyPdf(String fileName, String contentType) {
        if (contentType != null && contentType.toLowerCase().contains("pdf")) {
            return true;
        }
        return fileName != null && fileName.toLowerCase().endsWith(".pdf");
    }

    private static String sanitizeFileName(String name) {
        String n = name == null ? "resume" : name.trim();
        if (n.isEmpty()) n = "resume";
        n = n.replace("\\", "_").replace("/", "_");
        n = n.replaceAll("[\\p{Cntrl}]+", "");
        n = n.replaceAll("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]+", "_");
        n = n.replaceAll("_+", "_");
        if (n.length() > 100) n = n.substring(0, 100);
        return n;
    }
}

