package com.resume.analyzer.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.resume.analyzer.entity.MatchResult;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface MatchResultMapper extends BaseMapperPlus<MatchResult> {

    default List<MatchResult> findByResumeIdOrderByCreateTimeDesc(Long resumeId) {
        return selectList(new QueryWrapper<MatchResult>()
                .eq("resume_id", resumeId)
                .orderByDesc("create_time"));
    }

    default void deleteByResumeIdIn(List<Long> resumeIds) {
        if (resumeIds != null && !resumeIds.isEmpty()) {
            delete(new QueryWrapper<MatchResult>().in("resume_id", resumeIds));
        }
    }

    default void deleteByJobIdIn(List<Long> jobIds) {
        if (jobIds != null && !jobIds.isEmpty()) {
            delete(new QueryWrapper<MatchResult>().in("job_id", jobIds));
        }
    }

    @Select("SELECT COUNT(*) FROM match_result m "
            + "WHERE m.resume_id IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM resume r WHERE r.id = m.resume_id)")
    long countWithoutExistingResume();

    @Select("SELECT COUNT(*) FROM match_result m "
            + "WHERE m.job_id IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM job j WHERE j.id = m.job_id)")
    long countWithoutExistingJob();
}
