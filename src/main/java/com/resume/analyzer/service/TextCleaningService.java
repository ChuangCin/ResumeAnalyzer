package com.resume.analyzer.service;

import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

@Service
public class TextCleaningService {

    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\p{Cntrl}&&[^\r\n\t]]");
    private static final Pattern MANY_BLANK_LINES = Pattern.compile("(\\R\\s*){3,}");
    private static final Pattern MANY_SPACES = Pattern.compile("[ \\t]{2,}");

    /**
     * 双层清理：Tika 输出后仍需二次清理（控制字符过滤 + 格式规范化）。
     * 语义去噪可在后续迭代里接入（比如去页眉页脚/目录噪声等）。
     */
    public String clean(String raw) {
        if (raw == null) return "";
        String s = raw;
        s = s.replace("\u00A0", " "); // NBSP
        s = CONTROL_CHARS.matcher(s).replaceAll("");
        s = s.replace("\r\n", "\n");
        s = MANY_SPACES.matcher(s).replaceAll(" ");
        s = MANY_BLANK_LINES.matcher(s).replaceAll("\n\n");
        return s.trim();
    }
}

