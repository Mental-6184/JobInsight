package com.jobinsight.controller;

import com.jobinsight.common.PageResult;
import com.jobinsight.common.Result;
import com.jobinsight.service.CompanyService;
import com.jobinsight.vo.CompanyVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "企业信息", description = "企业列表、行业分类统计与详情查询")
@RestController
@RequestMapping("/api/v1/companies")
@RequiredArgsConstructor
public class CompanyController {

    private final CompanyService companyService;

    @Operation(summary = "分页查询企业列表")
    @GetMapping
    public Result<PageResult<CompanyVO>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String industry,
            @RequestParam(required = false) String companyType,
            @RequestParam(required = false) String city,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "12") int size) {
        return Result.success(companyService.listCompanies(keyword, industry, companyType, city, page, size));
    }

    @Operation(summary = "获取企业行业分类统计")
    @GetMapping("/categories")
    public Result<List<Map<String, Object>>> categories() {
        return Result.success(companyService.listIndustryStats());
    }

    @Operation(summary = "获取企业详情")
    @GetMapping("/{id}")
    public Result<CompanyVO> detail(@PathVariable Long id) {
        return Result.success(companyService.getCompanyDetail(id));
    }
}
