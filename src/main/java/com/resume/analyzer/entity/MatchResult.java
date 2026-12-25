package com.resume.analyzer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("match_result")
public class MatchResult {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long resumeId;

    private Long jobId;

    private String report;

    private Integer expectedSalary;

    private String preferredCity;

    private String salaryPriority;

    private String cityPriority;

    private Integer salaryMatchScore;

    private Integer cityMatchScore;

    private Integer finalScore;

    private Double vectorSimilarity;

    private Integer skillMatchScore;

    private Integer hardRequirementScore;

    private Integer candidateScore;

    private LocalDateTime createTime;
}
