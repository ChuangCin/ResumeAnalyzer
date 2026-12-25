package com.resume.analyzer.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.resume.analyzer.entity.MaintenanceConfirmation;
import org.apache.ibatis.annotations.Mapper;

import java.util.Optional;

@Mapper
public interface MaintenanceConfirmationMapper extends BaseMapperPlus<MaintenanceConfirmation> {

    default Optional<MaintenanceConfirmation> findTopByItemKeyOrderByConfirmedAtDesc(String itemKey) {
        return Optional.ofNullable(selectOne(new QueryWrapper<MaintenanceConfirmation>()
                .eq("item_key", itemKey)
                .orderByDesc("confirmed_at")
                .last("LIMIT 1")));
    }
}
