package com.resume.analyzer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库文档：支持 PDF、DOCX、Markdown 等，上传后异步分块与向量化。
 */
@Data
@TableName("knowledge_doc")
public class KnowledgeDoc {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String fileName;

    /** 文件格式：pdf, docx, md, txt 等 */
    private String format;

    /** 存储路径（MinIO 对象键或本地路径） */
    private String filePath;

    /** 文件 SHA-256，用于同一用户重复上传去重 */
    private String fileHash;

    /** 上传时的 MIME 类型 */
    private String contentType;

    /** processing=处理中, completed=已完成, failed=失败 */
    private String status;

    /** 解析或向量化失败原因 */
    @TableField("error_msg")
    private String errorMsg;

    /** 分块数量（向量化完成后写入） */
    private Integer chunkCount;

    private LocalDateTime uploadTime;

}
