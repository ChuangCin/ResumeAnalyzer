package com.resume.analyzer.controller;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.service.PdfExportService;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/pdf")
public class PdfController {

    private final PdfExportService pdfExportService;

    public PdfController(PdfExportService pdfExportService) {
        this.pdfExportService = pdfExportService;
    }

    /**
     * 异步导出：提交任务（避免大报告生成 > 5 秒阻塞请求）
     */
    @PostMapping("/export")
    public Result<?> export(@RequestBody PdfExportRequest req) {
        if (req == null || req.resumeId == null) return Result.error("resumeId 不能为空");
        return Result.success(pdfExportService.createResumeAnalysisExportTask(req.resumeId, req.userId, req.radarImageDataUrl));
    }

    /**
     * 轮询任务状态：DONE 时返回可下载的 presignedUrl
     */
    @GetMapping("/task/{taskId}")
    public Result<?> task(@PathVariable String taskId) {
        Map<Object, Object> meta = pdfExportService.getTask(taskId);
        Map<String, Object> ret = new HashMap<>();
        ret.putAll((Map) meta);
        Object status = meta.get("status");
        if ("DONE".equals(status)) {
            String objectKey = (String) meta.get("objectKey");
            if (objectKey != null && !objectKey.isBlank()) {
                ret.put("downloadUrl", pdfExportService.presignedUrl(objectKey, 600));
            }
        }
        return Result.success(ret);
    }

    public static class PdfExportRequest {
        public Long resumeId;
        public Long userId;
        /** ECharts getDataURL() 生成的 data:image/png;base64,... */
        public String radarImageDataUrl;
    }
}

