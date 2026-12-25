package com.resume.analyzer.service;

import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从 classpath:prompts/ 加载 .st 模板，使用 {占位符} 做简单替换。
 * 与相似项目提示词工程对齐，便于版本管理与迭代。
 */
@Service
public class PromptTemplateService {

    private static final String PREFIX = "classpath:prompts/";
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-zA-Z0-9_]+)}");

    private final ResourceLoader resourceLoader;
    private final ConcurrentHashMap<String, String> cache = new ConcurrentHashMap<>();

    public PromptTemplateService(ResourceLoader resourceLoader) {
        this.resourceLoader = resourceLoader;
    }

    /** 加载原始模板（带缓存） */
    public String load(String fileName) {
        return cache.computeIfAbsent(fileName, this::loadUncached);
    }

    private String loadUncached(String fileName) {
        Resource resource = resourceLoader.getResource(PREFIX + fileName);
        if (!resource.exists()) {
            throw new IllegalStateException("提示词文件不存在: " + PREFIX + fileName);
        }
        try {
            return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("读取提示词失败: " + fileName, e);
        }
    }

    /**
     * 将模板中的 {key} 替换为对应值（值中的 null 视为空串）。
     * 若模板含未替换占位符，调用方应在日志中留意。
     */
    public String render(String fileName, Map<String, String> variables) {
        String text = load(fileName);
        if (variables == null || variables.isEmpty()) {
            return text;
        }
        Matcher matcher = PLACEHOLDER.matcher(text);
        StringBuffer out = new StringBuffer(text.length() + 256);
        while (matcher.find()) {
            String key = matcher.group(1);
            if (!variables.containsKey(key)) {
                matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group(0)));
                continue;
            }
            String val = variables.get(key) == null ? "" : variables.get(key);
            matcher.appendReplacement(out, Matcher.quoteReplacement(val));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** 开发/测试时可清空缓存以便热更新资源 */
    public void clearCache() {
        cache.clear();
    }
}
