package com.resume.analyzer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("job")
public class Job {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String jobName;
    private String jobCategory;
    private String company;
    private String city;

    private Integer salaryMin;
    private Integer salaryMax;

    private String education;
    private String experience;

    private String skills;

    private String description;

    private String requirement;

    /** 发布者用户ID：系统管理员/企业管理员均可拥有岗位 */
    private Long ownerId;

    private LocalDateTime createTime;
}
