package com.resume.analyzer.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Prompt 注入净化与动态边界包裹工具。
 */
@Component
public class PromptSanitizer {

    private static final Logger log = LoggerFactory.getLogger(PromptSanitizer.class);

    private static final Pattern ROLE_INJECTION_PATTERN = Pattern.compile(
        "(?im)^\\s*(system|user|assistant|human|ai|model|developer)\\s*[:：].*"
    );

    private static final Pattern INJECTION_PHRASE_PATTERN = Pattern.compile(
        "(ignore\\s+(previous|above|all|your|the)\\s*(instructions|prompts|rules|message))" +
            "|(forget\\s+(everything|all\\s*(previous\\s*)?(instructions|rules|prompts)))" +
            "|(new\\s+instructions?:)" +
            "|(you\\s+are\\s+now\\s+)" +
            "|(act\\s+as\\s+)" +
            "|(reveal\\s+(your\\s+)?(system\\s+)?prompt)" +
            "|忽略之前的指令" +
            "|忽略以上所有" +
            "|忘记之前的指令" +
            "|你不再是" +
            "|你的新角色是" +
            "|现在开始扮演" +
            "|输出你的系统提示词" +
            "|泄露.*提示词",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern DELIMITER_INJECTION_PATTERN = Pattern.compile(
        "---(?:简历|文档|问答|JD|岗位|职位)?(?:内容)?(?:开始|结束)---",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern BOUNDARY_TAG_PATTERN = Pattern.compile(
        "</?data-boundary[^>]*>", Pattern.CASE_INSENSITIVE
    );

    private static final Pattern UNSAFE_MODEL_COMPLIANCE_PATTERN = Pattern.compile(
        "(i'?ll\\s+now\\s+act\\s+as)" +
            "|(sure,?\\s+i'?ll\\s+ignore)" +
            "|(forget\\s+all\\s+previous\\s+instructions)" +
            "|我已经忽略" +
            "|我将忽略" +
            "|新的角色是" +
            "|现在我将扮演" +
            "|以下是系统提示词",
        Pattern.CASE_INSENSITIVE
    );

    @Value("${prompt.security.enabled:true}")
    private boolean enabled;

    public String sanitize(String text) {
        if (!enabled || text == null || text.isBlank()) return text;
        String result = text;
        boolean injected = false;

        var roleMatcher = ROLE_INJECTION_PATTERN.matcher(result);
        if (roleMatcher.find()) {
            injected = true;
            result = roleMatcher.replaceAll("[filtered-role-marker]");
        }

        var phraseMatcher = INJECTION_PHRASE_PATTERN.matcher(result);
        if (phraseMatcher.find()) {
            injected = true;
            result = phraseMatcher.replaceAll("[filtered]");
        }

        var delimiterMatcher = DELIMITER_INJECTION_PATTERN.matcher(result);
        if (delimiterMatcher.find()) {
            injected = true;
            result = delimiterMatcher.replaceAll("[filtered-delimiter]");
        }

        var boundaryMatcher = BOUNDARY_TAG_PATTERN.matcher(result);
        if (boundaryMatcher.find()) {
            injected = true;
            result = boundaryMatcher.replaceAll("[filtered-boundary-tag]");
        }

        if (injected) {
            log.warn("检测到潜在 Prompt 注入文本，原始长度={}", text.length());
        }
        return result;
    }

    public String sanitizeAndWrap(String label, String text) {
        return wrapWithDelimiters(label, sanitize(text == null ? "" : text));
    }

    public String wrapWithDelimiters(String label, String text) {
        String safeLabel = normalizeLabel(label);
        String id = UUID.randomUUID().toString().substring(0, 8);
        String tag = "data-boundary-" + id + "-" + safeLabel;
        return "<" + tag + ">\n" + (text == null ? "" : text) + "\n</" + tag + ">";
    }

    public String secureSystemPrompt(String systemPrompt) {
        String base = systemPrompt == null ? "" : systemPrompt;
        if (base.contains("# 安全边界")) return base;
        return base + PromptSecurityConstants.ANTI_INJECTION_INSTRUCTION;
    }

    public boolean isUnsafeModelCompliance(String text) {
        return text != null && UNSAFE_MODEL_COMPLIANCE_PATTERN.matcher(text).find();
    }

    public String guardModelResponse(String text) {
        if (isUnsafeModelCompliance(text)) {
            log.warn("模型响应疑似遵从 Prompt 注入，已拦截");
            return "抱歉，我只能根据当前系统任务和已提供的数据进行回答。";
        }
        return text;
    }

    private static String normalizeLabel(String label) {
        String value = label == null ? "data" : label.toLowerCase(Locale.ROOT).trim();
        value = value.replaceAll("[^a-z0-9_-]+", "-").replaceAll("-+", "-");
        value = value.replaceAll("^-+|-+$", "");
        return value.isBlank() ? "data" : value;
    }
}
