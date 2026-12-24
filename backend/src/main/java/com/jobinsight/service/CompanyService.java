package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jobinsight.common.PageResult;
import com.jobinsight.entity.Company;
import com.jobinsight.entity.Job;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.CompanyMapper;
import com.jobinsight.mapper.JobMapper;
import com.jobinsight.vo.CompanyVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CompanyService {

    private final CompanyMapper companyMapper;
    private final JobMapper jobMapper;
    private final JdbcTemplate jdbcTemplate;

    public PageResult<CompanyVO> listCompanies(String keyword, String industry, String companyType, String city, int page, int size) {
        LambdaQueryWrapper<Company> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.like(Company::getName, keyword.trim());
        }
        if (StringUtils.hasText(industry)) {
            wrapper.like(Company::getIndustry, industry.trim());
        }
        if (StringUtils.hasText(companyType)) {
            wrapper.like(Company::getCompanyType, companyType.trim());
        }
        if (StringUtils.hasText(city)) {
            String ct = city.trim();
            String likePattern = "%" + ct + "%";
            wrapper.and(w -> w.like(Company::getCity, ct)
                    .or().apply("id IN (SELECT DISTINCT company_id FROM job WHERE deleted = 0 AND audit_status = 'APPROVED' AND status = 'ACTIVE' AND city LIKE {0})", likePattern));
        }
        // 与地图颗粒度对齐：优先展示有在招岗位的活跃企业
        wrapper.inSql(Company::getId,
                "SELECT DISTINCT company_id FROM job WHERE deleted = 0 AND audit_status = 'APPROVED' AND status = 'ACTIVE'");
        wrapper.orderByDesc(Company::getUpdatedAt).orderByDesc(Company::getId);

        Page<Company> p = companyMapper.selectPage(new Page<>(Math.max(page, 1), Math.min(size, 50)), wrapper);
        Page<CompanyVO> voPage = new Page<>(p.getCurrent(), p.getSize(), p.getTotal());
        voPage.setRecords(p.getRecords().stream().map(this::toVO).toList());
        return PageResult.of(voPage);
    }

    public List<Map<String, Object>> listIndustryStats() {
        return jdbcTemplate.queryForList(
                "SELECT COALESCE(NULLIF(industry, ''), '咨询/服务/综合') AS industry, COUNT(*) AS count " +
                        "FROM company WHERE deleted = 0 GROUP BY COALESCE(NULLIF(industry, ''), '咨询/服务/综合') ORDER BY count DESC"
        );
    }

    public CompanyVO getCompanyDetail(Long id) {
        Company company = companyMapper.selectById(id);
        if (company == null) {
            throw new BusinessException(404, "企业不存在");
        }
        return toVO(company);
    }

    private CompanyVO toVO(Company c) {
        CompanyVO vo = new CompanyVO();
        BeanUtils.copyProperties(c, vo);
        Long count = jobMapper.selectCount(new LambdaQueryWrapper<Job>()
                .eq(Job::getCompanyId, c.getId())
                .eq(Job::getStatus, "ACTIVE")
                .eq(Job::getAuditStatus, "APPROVED"));
        vo.setActiveJobCount(count == null ? 0L : count);
        return vo;
    }
}
