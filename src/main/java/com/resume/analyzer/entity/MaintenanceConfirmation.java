package com.resume.analyzer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("maintenance_confirmation")
public class MaintenanceConfirmation {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String itemKey;

    private String label;

    private Long issueCount;

    private Long confirmedBy;

    private LocalDateTime confirmedAt;

    private String note;
}
