package com.resume.analyzer.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class AIService {

    private static final Logger log = LoggerFactory.getLogger(AIService.class);

    private static final String RESUME_SYSTEM = "resume-analysis-system.st";
    private static final String RESUME_USER = "resume-analysis-user.st";
    private static final String JOB_SYSTEM = "job-match-system.st";
    private static final String JOB_USER = "job-match-user.st";

    @Value("${deepseek.api-key}")
    private String apiKey;

    @Value("${deepseek.url:https://api.deepseek.com/v1/chat/completions}")
    private String apiUrl;

    @Value("${deepseek.model:deepseek-chat}")
    private String model;

    @Value("${deepseek.temperature:0.2}")
    private double temperature;

    @Value("${deepseek.connect-timeout-ms:10000}")
    private int connectTimeoutMs;

    @Value("${deepseek.read-timeout-ms:90000}")
    private int readTimeoutMs;

    private final PromptTemplateService promptTemplateService;
    private final PromptSanitizer promptSanitizer;

    public AIService(PromptTemplateService promptTemplateService, PromptSanitizer promptSanitizer) {
        this.promptTemplateService = promptTemplateService;
        this.promptSanitizer = promptSanitizer;
    }

    public String analyzeResume(String content) {
        String safe = promptSanitizer.sanitizeAndWrap("resume", content);
        String currentDate = LocalDate.now(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.ISO_LOCAL_DATE);
        String currentYear = currentDate.substring(0, 4);
        Map<String, String> variables = Map.of(
                "resumeText", safe,
                "currentDate", currentDate,
                "currentYear", currentYear
        );
        String system = promptTemplateService.render(RESUME_SYSTEM, variables);
        String user = promptTemplateService.render(RESUME_USER, variables);
        return callDeepSeek("resume-analysis", system, user);
    }

    public String matchJob(String resumeContent, String jobDescription) {
        String resume = promptSanitizer.sanitizeAndWrap("resume", resumeContent);
        String jd = promptSanitizer.sanitizeAndWrap("job-description", jobDescription);
        String system = promptTemplateService.load(JOB_SYSTEM);
        String user = promptTemplateService.render(JOB_USER, Map.of(
                "resumeContent", resume,
                "jobDescription", jd
        ));
        return callDeepSeek("job-match", system, user);
    }

    private String callDeepSeek(String purpose, String systemPrompt, String userPrompt) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Math.max(1000, connectTimeoutMs));
        requestFactory.setReadTimeout(Math.max(5000, readTimeoutMs));
        RestTemplate restTemplate = new RestTemplate(requestFactory);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("temperature", temperature);
        body.put("response_format", Map.of("type", "json_object"));

        List<Map<String, String>> messages = new ArrayList<>();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            messages.add(Map.of("role", "system", "content", promptSanitizer.secureSystemPrompt(systemPrompt)));
        }
        messages.add(Map.of("role", "user", "content", userPrompt == null ? "" : userPrompt));

        body.put("messages", messages);

        HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);
        long start = System.currentTimeMillis();
        ResponseEntity<Map> response = restTemplate.postForEntity(apiUrl, request, Map.class);
        long elapsed = System.currentTimeMillis() - start;
        log.info("DeepSeek 调用完成 purpose={}, model={}, elapsedMs={}, status={}", purpose, model, elapsed, response.getStatusCode());

        Map result = response.getBody();
        if (result == null) {
            throw new IllegalStateException("DeepSeek 返回为空");
        }

        List choices = (List) result.get("choices");
        if (choices == null || choices.isEmpty()) {
            throw new IllegalStateException("DeepSeek 返回缺少 choices");
        }
        Map choice = (Map) choices.get(0);
        Map message = (Map) choice.get("message");
        if (message == null || message.get("content") == null) {
            throw new IllegalStateException("DeepSeek 返回缺少 message.content");
        }

        return promptSanitizer.guardModelResponse(message.get("content").toString());
    }
}
