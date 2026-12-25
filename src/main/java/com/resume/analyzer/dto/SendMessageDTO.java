package com.resume.analyzer.dto;

import lombok.Data;

@Data
public class SendMessageDTO {
    /** 接收者用户 ID */
    private Long receiverId;
    /** 关联简历ID（当前端拿不到 receiverId 时可用） */
    private Long resumeId;
    /** 标题 */
    private String title;
    /** 内容 */
    private String content;

    /** 关联岗位ID */
    private Long jobId;
}
