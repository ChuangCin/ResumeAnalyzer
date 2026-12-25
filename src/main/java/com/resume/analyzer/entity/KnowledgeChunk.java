package com.resume.analyzer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 知识库文档分块：用于 RAG 检索。当前按文本检索（关键词/相似度），可扩展存储向量。
 */
@Data
@TableName("knowledge_chunk")
public class KnowledgeChunk {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long knowledgeDocId;

    private Long userId;

    private String content;

    /** 块在同一文档内的顺序 */
    private Integer sortOrder;

    public static KnowledgeChunk of(Long docId, Long userId, String content, int sortOrder) {
        KnowledgeChunk c = new KnowledgeChunk();
        c.setKnowledgeDocId(docId);
        c.setUserId(userId);
        c.setContent(content);
        c.setSortOrder(sortOrder);
        return c;
    }
}
