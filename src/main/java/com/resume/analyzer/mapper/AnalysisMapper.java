package com.resume.analyzer.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.resume.analyzer.entity.AnalysisResult;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AnalysisMapper extends BaseMapperPlus<AnalysisResult> {

    default List<AnalysisResult> findByResumeId(Long resumeId) {
        return selectList(new QueryWrapper<AnalysisResult>().eq("resume_id", resumeId));
    }

    default List<AnalysisResult> findByJobId(Long jobId) {
        return selectList(new QueryWrapper<AnalysisResult>().eq("job_id", jobId));
    }

    default List<AnalysisResult> findByJobIdIn(List<Long> jobIds) {
        if (jobIds == null || jobIds.isEmpty()) return List.of();
        return selectList(new QueryWrapper<AnalysisResult>().in("job_id", jobIds));
    }

    default void deleteByResumeIdIn(List<Long> resumeIds) {
        if (resumeIds != null && !resumeIds.isEmpty()) {
            delete(new QueryWrapper<AnalysisResult>().in("resume_id", resumeIds));
        }
    }

    default void deleteByJobIdIn(List<Long> jobIds) {
        if (jobIds != null && !jobIds.isEmpty()) {
            delete(new QueryWrapper<AnalysisResult>().in("job_id", jobIds));
        }
    }

    @Select("SELECT COUNT(*) FROM analysis_result a "
            + "WHERE a.resume_id IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM resume r WHERE r.id = a.resume_id)")
    long countWithoutExistingResume();

    @Select("SELECT COUNT(*) FROM analysis_result a "
            + "WHERE a.job_id IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM job j WHERE j.id = a.job_id)")
    long countWithoutExistingJob();

    default AnalysisResult findTopByResumeIdOrderByCreateTimeDesc(Long resumeId) {
        return selectOne(new QueryWrapper<AnalysisResult>()
                .eq("resume_id", resumeId)
                .orderByDesc("create_time")
                .last("LIMIT 1"));
    }
}
