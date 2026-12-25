package com.resume.analyzer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("analysis_result")
public class AnalysisResult {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long resumeId;

    private Long jobId;

    private String summary; // 核心评价

    private String highlights; // 优势亮点

    private Integer score;

    private Integer skillScore;
    private Integer experienceScore;
    private Integer structureScore;
    private Integer expressionScore;
    private Integer completenessScore;

    private String suggestions; // 改进建议

    private LocalDateTime createTime;
}
