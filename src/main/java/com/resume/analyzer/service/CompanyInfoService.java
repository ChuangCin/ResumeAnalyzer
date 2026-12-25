package com.resume.analyzer.service;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.dto.CompanyInfoDTO;
import com.resume.analyzer.entity.CompanyInfo;
import com.resume.analyzer.mapper.CompanyInfoMapper;
import com.resume.analyzer.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
public class CompanyInfoService {
    private final CompanyInfoMapper companyInfoMapper;
    private final UserMapper userMapper;

    public CompanyInfoService(CompanyInfoMapper companyInfoMapper, UserMapper userMapper) {
        this.companyInfoMapper = companyInfoMapper;
        this.userMapper = userMapper;
    }

    public Result<CompanyInfo> getByOwnerId(Long ownerId) {
        if (ownerId == null) return Result.error("请先登录");
        return Result.success(companyInfoMapper.findByOwnerId(ownerId).orElse(null));
    }

    public Result<CompanyInfo> saveOrUpdate(Long ownerId, CompanyInfoDTO dto) {
        if (ownerId == null) return Result.error("请先登录");
        var user = userMapper.findById(ownerId).orElse(null);
        if (user == null || user.getRole() == null || !"enterprise_admin".equalsIgnoreCase(user.getRole())) {
            return Result.error("仅企业管理员可管理企业信息");
        }
        CompanyInfo info = companyInfoMapper.findByOwnerId(ownerId).orElse(new CompanyInfo());
        info.setOwnerId(ownerId);
        info.setCompanyName(dto.getCompanyName());
        info.setCompanyLogo(dto.getCompanyLogo());
        info.setCompanyCode(dto.getCompanyCode());
        info.setIndustry(dto.getIndustry());
        info.setCompanySize(dto.getCompanySize());
        info.setCity(dto.getCity());
        info.setAddress(dto.getAddress());
        info.setWebsite(dto.getWebsite());
        info.setCompanyDesc(dto.getCompanyDesc());
        info.setHrName(dto.getHrName());
        info.setHrPhone(dto.getHrPhone());
        info.setHrEmail(dto.getHrEmail());
        if (info.getCreateTime() == null) info.setCreateTime(LocalDateTime.now());
        return Result.success(companyInfoMapper.save(info));
    }
}
