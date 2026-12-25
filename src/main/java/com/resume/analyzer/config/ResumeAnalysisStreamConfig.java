package com.resume.analyzer.config;

import com.resume.analyzer.common.constant.AsyncTaskStreamConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;

import java.time.Duration;

@Configuration
public class ResumeAnalysisStreamConfig {

    private static final Logger log = LoggerFactory.getLogger(ResumeAnalysisStreamConfig.class);

    private static StreamMessageListenerContainer.StreamMessageListenerContainerOptions<String, org.springframework.data.redis.connection.stream.MapRecord<String, String, String>> baseOptions(
            long timeoutMs, long pollTimeoutMs) {
        return StreamMessageListenerContainer.StreamMessageListenerContainerOptions.builder()
                .pollTimeout(Duration.ofMillis(Math.max(200, Math.min(pollTimeoutMs, timeoutMs - 500))))
                .batchSize(10)
                .errorHandler(t -> log.error("Redis Stream listener container error", t))
                .build();
    }

    @Bean
    @Qualifier("resumeAnalysisStreamContainer")
    public StreamMessageListenerContainer<String, org.springframework.data.redis.connection.stream.MapRecord<String, String, String>> resumeAnalysisStreamContainer(
            RedisConnectionFactory factory,
            @Value("${spring.data.redis.timeout:15000}") long timeoutMs,
            @Value("${redis.stream.poll-timeout-ms:" + AsyncTaskStreamConstants.POLL_INTERVAL_MS + "}") long pollTimeoutMs
    ) {
        return StreamMessageListenerContainer.create(factory, baseOptions(timeoutMs, pollTimeoutMs));
    }

    /** 知识库向量化专用容器（与简历分析 Stream 隔离；关闭消费者时不创建） */
    @Bean
    @Qualifier("knowledgeVectorizeStreamContainer")
    @ConditionalOnProperty(name = "knowledge.vectorize.consumer-enabled", havingValue = "true", matchIfMissing = true)
    public StreamMessageListenerContainer<String, org.springframework.data.redis.connection.stream.MapRecord<String, String, String>> knowledgeVectorizeStreamContainer(
            RedisConnectionFactory factory,
            @Value("${spring.data.redis.timeout:15000}") long timeoutMs,
            @Value("${redis.stream.poll-timeout-ms:" + AsyncTaskStreamConstants.POLL_INTERVAL_MS + "}") long pollTimeoutMs
    ) {
        return StreamMessageListenerContainer.create(factory, baseOptions(timeoutMs, pollTimeoutMs));
    }
}

