package com.resume.analyzer.service;

import com.itextpdf.html2pdf.ConverterProperties;
import com.itextpdf.html2pdf.HtmlConverter;
import com.itextpdf.html2pdf.resolver.font.DefaultFontProvider;
import com.resume.analyzer.entity.AnalysisResult;
import com.resume.analyzer.entity.Resume;
import com.resume.analyzer.mapper.AnalysisMapper;
import com.resume.analyzer.mapper.ResumeMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * PDF 导出服务：
 * - Thymeleaf 模板负责 HTML/CSS
 * - iText pdfHTML（html2pdf）负责 HTML -> PDF
 * - Redis Stream 异步化任务（大报告避免阻塞）
 * - 生成后上传 MinIO，再通过轮询获取下载链接
 */
@Service
public class PdfExportService {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ResumeMapper resumeMapper;
    private final AnalysisMapper analysisMapper;
    private final MinioService minioService;
    private final StringRedisTemplate redisTemplate;
    private final TemplateEngine templateEngine;

    private final String streamKey;
    private final long streamMaxLen;

    public PdfExportService(
            ResumeMapper resumeMapper,
            AnalysisMapper analysisMapper,
            MinioService minioService,
            StringRedisTemplate redisTemplate,
            TemplateEngine templateEngine,
            @Value("${pdf.export.stream-key:pdf:export}") String streamKey,
            @Value("${pdf.export.stream-maxlen:2000}") long streamMaxLen
    ) {
        this.resumeMapper = resumeMapper;
        this.analysisMapper = analysisMapper;
        this.minioService = minioService;
        this.redisTemplate = redisTemplate;
        this.templateEngine = templateEngine;
        this.streamKey = streamKey;
        this.streamMaxLen = Math.max(100, streamMaxLen);
    }

    public Map<String, Object> createResumeAnalysisExportTask(Long resumeId, Long userId, String radarImageDataUrl) {
        if (resumeId == null) throw new IllegalArgumentException("resumeId 不能为空");
        String taskId = UUID.randomUUID().toString();

        Map<String, String> body = new HashMap<>();
        body.put("taskId", taskId);
        body.put("resumeId", String.valueOf(resumeId));
        if (userId != null) body.put("userId", String.valueOf(userId));
        body.put("retry", "0");

        Map<String, String> meta = new HashMap<>();
        meta.put("status", "PENDING");
        meta.put("resumeId", String.valueOf(resumeId));
        if (userId != null) meta.put("userId", String.valueOf(userId));
        meta.put("createdAt", String.valueOf(System.currentTimeMillis()));
        if (radarImageDataUrl != null && radarImageDataUrl.startsWith("data:image/")) {
            // 直接存 dataURL（png base64），用于模板嵌入
            meta.put("radarImageDataUrl", radarImageDataUrl);
        }
        redisTemplate.opsForHash().putAll(taskKey(taskId), meta);

        redisTemplate.opsForStream().add(StreamRecords.newRecord().ofMap(body).withStreamKey(streamKey));
        try {
            redisTemplate.opsForStream().trim(streamKey, streamMaxLen, true);
        } catch (Exception ignored) {
        }

        Map<String, Object> ret = new HashMap<>();
        ret.put("taskId", taskId);
        ret.put("status", "PENDING");
        return ret;
    }

    public Map<Object, Object> getTask(String taskId) {
        if (taskId == null || taskId.isBlank()) return Map.of();
        return redisTemplate.opsForHash().entries(taskKey(taskId));
    }

    public void setTaskRunning(String taskId) {
        redisTemplate.opsForHash().put(taskKey(taskId), "status", "RUNNING");
    }

    public void setTaskFailed(String taskId, String errorMsg) {
        redisTemplate.opsForHash().put(taskKey(taskId), "status", "FAILED");
        if (errorMsg != null && !errorMsg.isBlank()) {
            redisTemplate.opsForHash().put(taskKey(taskId), "error", errorMsg);
        }
    }

    public void setTaskDone(String taskId, String objectKey) {
        redisTemplate.opsForHash().put(taskKey(taskId), "status", "DONE");
        redisTemplate.opsForHash().put(taskKey(taskId), "objectKey", objectKey);
    }

    public byte[] renderResumeAnalysisPdfBytes(Long resumeId, String radarImageDataUrl) {
        Resume resume = resumeMapper.findById(resumeId).orElse(null);
        if (resume == null) throw new IllegalArgumentException("简历不存在");

        AnalysisResult analysis = analysisMapper.findTopByResumeIdOrderByCreateTimeDesc(resumeId);
        if (analysis == null) throw new IllegalStateException("没有分析结果");

        Map<String, Object> model = buildModel(resume, analysis);
        if (radarImageDataUrl != null && radarImageDataUrl.startsWith("data:image/")) {
            model.put("radarImageDataUrl", radarImageDataUrl);
        }
        Context ctx = new Context(Locale.SIMPLIFIED_CHINESE, model);
        String html = templateEngine.process("pdf/resume-analysis", ctx);

        ConverterProperties props = new ConverterProperties();
        props.setCharset(StandardCharsets.UTF_8.name());

        DefaultFontProvider fontProvider = new DefaultFontProvider(false, false, false);
        try (InputStream fontStream = getClass().getClassLoader().getResourceAsStream("fonts/ZhuqueFangsong-Regular.ttf")) {
            if (fontStream != null) {
                byte[] fontBytes = fontStream.readAllBytes();
                fontProvider.addFont(fontBytes);
            }
        } catch (Exception ignored) {
        }
        props.setFontProvider(fontProvider);

        ByteArrayOutputStream baos = new ByteArrayOutputStream(256 * 1024);
        HtmlConverter.convertToPdf(html, baos, props);
        return baos.toByteArray();
    }

    public String uploadPdfToMinio(byte[] pdfBytes, String objectKey) throws Exception {
        return minioService.uploadStream(new ByteArrayInputStream(pdfBytes), pdfBytes.length, "application/pdf", objectKey);
    }

    public String presignedUrl(String objectKey, int expireSeconds) {
        return minioService.getPresignedUrl(objectKey, expireSeconds);
    }

    private Map<String, Object> buildModel(Resume resume, AnalysisResult a) {
        Map<String, Object> m = new HashMap<>();
        m.put("fileName", resume.getFileName() != null ? resume.getFileName() : "resume");
        m.put("createTime", a.getCreateTime() != null ? DATE_FORMAT.format(a.getCreateTime()) : "--");
        m.put("summary", safe(a.getSummary()));
        m.put("score", a.getScore() != null ? a.getScore() : 0);
        m.put("skillScore", a.getSkillScore() != null ? a.getSkillScore() : 0);
        m.put("experienceScore", a.getExperienceScore() != null ? a.getExperienceScore() : 0);
        m.put("structureScore", a.getStructureScore() != null ? a.getStructureScore() : 0);
        m.put("expressionScore", a.getExpressionScore() != null ? a.getExpressionScore() : 0);
        m.put("completenessScore", a.getCompletenessScore() != null ? a.getCompletenessScore() : 0);

        List<String> advantages = new ArrayList<>();
        String h = a.getHighlights();
        if (h != null && !h.isBlank()) {
            for (String s : h.split("[,，。、；;]")) {
                String t = s.trim();
                if (!t.isEmpty()) advantages.add(t);
            }
        }
        m.put("advantages", advantages);

        List<Map<String, String>> suggestions = new ArrayList<>();
        try {
            String raw = a.getSuggestions();
            if (raw != null && !raw.isBlank()) {
                com.fasterxml.jackson.databind.JsonNode node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
                suggestions.addAll(flattenSuggestions(node));
            }
        } catch (Exception ignored) {
        }
        m.put("suggestions", suggestions);
        return m;
    }

    private List<Map<String, String>> flattenSuggestions(com.fasterxml.jackson.databind.JsonNode node) {
        List<Map<String, String>> out = new ArrayList<>();
        if (node == null || node.isNull()) return out;
        if (node.isArray()) {
            for (com.fasterxml.jackson.databind.JsonNode it : node) out.add(oneSuggestion("medium", it));
            return out;
        }
        for (String p : List.of("high", "medium", "low")) {
            com.fasterxml.jackson.databind.JsonNode arr = node.get(p);
            if (arr != null && arr.isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode it : arr) out.add(oneSuggestion(p, it));
            }
        }
        return out;
    }

    private Map<String, String> oneSuggestion(String priority, com.fasterxml.jackson.databind.JsonNode it) {
        Map<String, String> m = new HashMap<>();
        m.put("priority", priority);
        m.put("category", markdownBoldToHtml(suggestionText(it, "category")));
        m.put("title", markdownBoldToHtml(suggestionText(it, "title")));
        m.put("content", markdownBoldToHtml(suggestionText(it, "content")));
        return m;
    }

    private static String suggestionText(com.fasterxml.jackson.databind.JsonNode it, String field) {
        if (it == null || !it.has(field) || it.get(field).isNull()) {
            return "";
        }
        return it.get(field).asText("");
    }

    private static String safe(String s) {
        if (s == null) return "";
        return s.replaceAll("[\\p{So}\\p{Cs}]", "").trim();
    }

    /**
     * 与前端一致：先清理异常符号与 trim，再 HTML 转义，再把 **x** 转为 &lt;strong&gt;，去掉未成对 **。
     */
    private static String markdownBoldToHtml(String raw) {
        String t = safe(raw);
        if (t.isEmpty()) {
            return "";
        }
        String s = htmlEscape(t);
        s = s.replaceAll("\\*\\*([\\s\\S]+?)\\*\\*", "<strong>$1</strong>");
        s = s.replace("**", "");
        return s;
    }

    private static String htmlEscape(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private static String taskKey(String taskId) {
        return "pdf:task:" + taskId;
    }
}

