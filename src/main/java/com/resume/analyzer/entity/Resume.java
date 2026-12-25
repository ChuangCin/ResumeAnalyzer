package com.resume.analyzer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("resume")
public class Resume {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String fileName;

    /** 本地路径或 MinIO 对象键（objectKey），用于删除时定位文件 */
    private String filePath;

    /** MinIO 文件访问地址（上传到 MinIO 时写入） */
    private String fileUrl;

    private LocalDateTime uploadTime;

    private String content;

    /** 基于内容的 SHA-256，用于去重 */
    private String fileHash;

    /** 上传时的原始 contentType（可能为空） */
    private String contentType;

    /**
     * 处理状态：UPLOADED / PARSED / FAILED / ANALYZING / ANALYZED
     * （与异步分析/重试逻辑配合）
     */
    private String status;

    /** 失败原因（解析失败/不支持/扫描版PDF等），便于前端提示 */
    @TableField("error_msg")
    private String errorMsg;

    private String skills;
    private String education;
    private String experience;


}
