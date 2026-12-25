package com.resume.analyzer.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.resume.analyzer.entity.CompanyInfo;
import org.apache.ibatis.annotations.Mapper;

import java.util.Optional;

@Mapper
public interface CompanyInfoMapper extends BaseMapperPlus<CompanyInfo> {

    default Optional<CompanyInfo> findByOwnerId(Long ownerId) {
        return Optional.ofNullable(selectOne(new QueryWrapper<CompanyInfo>().eq("owner_id", ownerId)));
    }

    default void deleteByOwnerId(Long ownerId) {
        delete(new QueryWrapper<CompanyInfo>().eq("owner_id", ownerId));
    }
}
