package com.resume.analyzer.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.resume.analyzer.entity.Job;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface JobMapper extends BaseMapperPlus<Job> {

    default List<Job> findByOwnerId(Long ownerId) {
        return selectList(new QueryWrapper<Job>().eq("owner_id", ownerId));
    }

    default void deleteByOwnerId(Long ownerId) {
        delete(new QueryWrapper<Job>().eq("owner_id", ownerId));
    }

    @Select("SELECT COUNT(*) FROM job j "
            + "WHERE j.owner_id IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM user u WHERE u.id = j.owner_id)")
    long countWithoutExistingOwner();
}
