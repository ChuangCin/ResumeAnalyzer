package com.resume.analyzer.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.resume.analyzer.entity.KnowledgeChunk;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Set;

@Mapper
public interface KnowledgeChunkMapper extends BaseMapperPlus<KnowledgeChunk> {

    default List<KnowledgeChunk> findByUserIdOrderByKnowledgeDocIdAscSortOrderAsc(Long userId) {
        return selectList(new QueryWrapper<KnowledgeChunk>()
                .eq("user_id", userId)
                .orderByAsc("knowledge_doc_id", "sort_order"));
    }

    default List<KnowledgeChunk> findByUserIdAndKnowledgeDocIdInOrderByKnowledgeDocIdAscSortOrderAsc(
            Long userId, Set<Long> knowledgeDocIds) {
        if (knowledgeDocIds == null || knowledgeDocIds.isEmpty()) return List.of();
        return selectList(new QueryWrapper<KnowledgeChunk>()
                .eq("user_id", userId)
                .in("knowledge_doc_id", knowledgeDocIds)
                .orderByAsc("knowledge_doc_id", "sort_order"));
    }

    default long countByUserId(Long userId) {
        return selectCount(new QueryWrapper<KnowledgeChunk>().eq("user_id", userId));
    }

    default List<Long> findIdsByKnowledgeDocId(Long docId) {
        return selectObjs(new QueryWrapper<KnowledgeChunk>()
                .select("id")
                .eq("knowledge_doc_id", docId))
                .stream()
                .map(value -> ((Number) value).longValue())
                .toList();
    }

    default void deleteByKnowledgeDocId(Long knowledgeDocId) {
        delete(new QueryWrapper<KnowledgeChunk>().eq("knowledge_doc_id", knowledgeDocId));
    }

    default long countByKnowledgeDocId(Long knowledgeDocId) {
        return selectCount(new QueryWrapper<KnowledgeChunk>().eq("knowledge_doc_id", knowledgeDocId));
    }

    default boolean existsByIdAndUserId(Long id, Long userId) {
        return selectCount(new QueryWrapper<KnowledgeChunk>().eq("id", id).eq("user_id", userId)) > 0;
    }

    default boolean existsByIdAndUserIdAndKnowledgeDocIdIn(Long id, Long userId, Set<Long> knowledgeDocIds) {
        if (knowledgeDocIds == null || knowledgeDocIds.isEmpty()) return false;
        return selectCount(new QueryWrapper<KnowledgeChunk>()
                .eq("id", id)
                .eq("user_id", userId)
                .in("knowledge_doc_id", knowledgeDocIds)) > 0;
    }

    default List<Long> findAllIdsByUserId(Long userId) {
        return selectObjs(new QueryWrapper<KnowledgeChunk>()
                .select("id")
                .eq("user_id", userId))
                .stream()
                .map(value -> ((Number) value).longValue())
                .toList();
    }

    default void deleteByUserId(Long userId) {
        delete(new QueryWrapper<KnowledgeChunk>().eq("user_id", userId));
    }

    @Select("SELECT COUNT(*) FROM knowledge_chunk c "
            + "WHERE c.knowledge_doc_id IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM knowledge_doc d WHERE d.id = c.knowledge_doc_id)")
    long countWithoutExistingDoc();
}
