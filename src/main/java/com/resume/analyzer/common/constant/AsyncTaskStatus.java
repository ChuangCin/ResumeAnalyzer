package com.resume.analyzer.common.constant;

/**
 * 异步任务状态：用于上传后异步分析、前端轮询展示、失败重试。
 */
public enum AsyncTaskStatus {
    PENDING,
    PROCESSING,
    AI_ANALYZING,
    SAVING,
    COMPLETED,
    FAILED
}
