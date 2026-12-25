package com.resume.analyzer.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.resume.analyzer.entity.Resume;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ResumeMapper extends BaseMapperPlus<Resume> {

    default List<Resume> findByUserIdOrderByUploadTimeDesc(Long userId) {
        return selectList(new QueryWrapper<Resume>().eq("user_id", userId).orderByDesc("upload_time"));
    }

    default Page<Resume> findByUserIdOrderByUploadTimeDesc(Long userId, Page<Resume> page) {
        return selectPage(page, new QueryWrapper<Resume>().eq("user_id", userId).orderByDesc("upload_time"));
    }

    default Resume findTopByUserIdAndFileHashOrderByUploadTimeDesc(Long userId, String fileHash) {
        return selectOne(new QueryWrapper<Resume>()
                .eq("user_id", userId)
                .eq("file_hash", fileHash)
                .orderByDesc("upload_time")
                .last("LIMIT 1"));
    }

    default void deleteByUserId(Long userId) {
        delete(new QueryWrapper<Resume>().eq("user_id", userId));
    }

    @Select("SELECT COUNT(*) FROM resume r "
            + "WHERE r.user_id IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM user u WHERE u.id = r.user_id)")
    long countWithoutExistingUser();
}
