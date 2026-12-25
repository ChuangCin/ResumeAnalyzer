package com.resume.analyzer.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.resume.analyzer.entity.KnowledgeDoc;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface KnowledgeDocMapper extends BaseMapperPlus<KnowledgeDoc> {

    default List<KnowledgeDoc> findByUserIdOrderByUploadTimeDesc(Long userId) {
        return selectList(new QueryWrapper<KnowledgeDoc>()
                .eq("user_id", userId)
                .orderByDesc("upload_time"));
    }

    default KnowledgeDoc findTopByUserIdAndFileHashOrderByUploadTimeDesc(Long userId, String fileHash) {
        return selectOne(new QueryWrapper<KnowledgeDoc>()
                .eq("user_id", userId)
                .eq("file_hash", fileHash)
                .orderByDesc("upload_time")
                .last("LIMIT 1"));
    }

    default long countByUserId(Long userId) {
        return selectCount(new QueryWrapper<KnowledgeDoc>().eq("user_id", userId));
    }

    default long countByUserIdAndStatus(Long userId, String status) {
        return selectCount(new QueryWrapper<KnowledgeDoc>().eq("user_id", userId).eq("status", status));
    }

    default List<KnowledgeDoc> findByUserIdAndStatusOrderByUploadTimeAsc(Long userId, String status) {
        return selectList(new QueryWrapper<KnowledgeDoc>()
                .eq("user_id", userId)
                .eq("status", status)
                .orderByAsc("upload_time"));
    }

    default void deleteByUserId(Long userId) {
        delete(new QueryWrapper<KnowledgeDoc>().eq("user_id", userId));
    }

    @Select("SELECT COUNT(*) FROM knowledge_doc d "
            + "WHERE d.user_id IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM user u WHERE u.id = d.user_id)")
    long countWithoutExistingUser();
}
