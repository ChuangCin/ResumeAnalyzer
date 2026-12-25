package com.resume.analyzer.controller;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.dto.CompanyInfoDTO;
import com.resume.analyzer.entity.CompanyInfo;
import com.resume.analyzer.service.CompanyInfoService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/company-info")
public class CompanyInfoController {
    private final CompanyInfoService companyInfoService;

    public CompanyInfoController(CompanyInfoService companyInfoService) {
        this.companyInfoService = companyInfoService;
    }

    @GetMapping
    public Result<CompanyInfo> get(@RequestParam Long ownerId) {
        return companyInfoService.getByOwnerId(ownerId);
    }

    @PostMapping
    public Result<CompanyInfo> save(@RequestParam Long ownerId, @RequestBody CompanyInfoDTO dto) {
        return companyInfoService.saveOrUpdate(ownerId, dto);
    }
}
