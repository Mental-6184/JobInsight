package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jobinsight.common.PageResult;
import com.jobinsight.dto.JobQueryDTO;
import com.jobinsight.entity.*;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.*;
import com.jobinsight.vo.JobDetailVO;
import com.jobinsight.vo.JobFilterOptionsVO;
import com.jobinsight.vo.JobVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
public class JobService {

    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final JobSkillMapper jobSkillMapper;
    private final JobSourceMapper jobSourceMapper;
    private final StatsMapper statsMapper;

    public PageResult<JobVO> searchJobs(JobQueryDTO query) {
        int pageNum = query.getPage() == null || query.getPage() < 1 ? 1 : query.getPage();
        int pageSize = query.getSize() == null || query.getSize() < 1 ? 20 : Math.min(query.getSize(), 100);
        Page<JobVO> page = new Page<>(pageNum, pageSize);
        IPage<JobVO> result = jobMapper.selectJobPage(page, query);
        for (JobVO vo : result.getRecords()) {
            vo.setSkills(jobSkillMapper.selectSkillNamesByJobId(vo.getId()));
        }
        return PageResult.of(result);
    }

    public JobDetailVO getJobDetail(Long jobId, Long currentUserId,
                                    boolean favorited, String applicationStatus) {
        Job job = jobMapper.selectById(jobId);
        if (job == null) {
            throw new BusinessException(404, "岗位不存在");
        }
        Company company = companyMapper.selectById(job.getCompanyId());
        JobSource source = jobSourceMapper.selectOne(new LambdaQueryWrapper<JobSource>()
                .eq(JobSource::getJobId, jobId).last("LIMIT 1"));
        List<String> skills = jobSkillMapper.selectSkillNamesByJobId(jobId);

        JobDetailVO detail = new JobDetailVO();
        BeanUtils.copyProperties(job, detail);
        detail.setSkills(skills);
        if (company != null) {
            detail.setCompanyName(company.getName());
            detail.setIndustry(company.getIndustry());
            detail.setCompanyType(company.getCompanyType());
            detail.setCompanyScale(company.getScale());
            detail.setCompanyWebsite(company.getWebsite());
            detail.setCompanyDescription(company.getDescription());
        }
        if (source != null) {
            detail.setSourceType(source.getSourceType());
            detail.setSourceName(source.getSourceName());
            detail.setSourceUrl(source.getSourceUrl());
        }
        detail.setFavorited(favorited);
        detail.setApplicationStatus(applicationStatus);

        // 相关岗位推荐（排除当前岗位，按企业+标题去重）
        JobQueryDTO relQuery = new JobQueryDTO();
        relQuery.setCategory(job.getCategory());
        relQuery.setStatus("ACTIVE");
        relQuery.setPage(1);
        relQuery.setSize(18);
        java.util.Set<String> seenKeys = new java.util.HashSet<>();
        seenKeys.add(job.getCompanyId() + "::" + (job.getTitle() == null ? "" : job.getTitle().trim()));
        List<JobVO> related = jobMapper.selectJobPage(new Page<>(1, 18), relQuery).getRecords()
                .stream()
                .filter(j -> !j.getId().equals(jobId))
                .filter(j -> seenKeys.add(j.getCompanyId() + "::" + (j.getTitle() == null ? "" : j.getTitle().trim())))
                .limit(5)
                .peek(j -> j.setSkills(jobSkillMapper.selectSkillNamesByJobId(j.getId())))
                .toList();
        detail.setRelatedJobs(related);
        return detail;
    }

    public JobFilterOptionsVO getFilterOptions() {
        List<String> cities = statsMapper.selectCityTop(40).stream()
                .map(m -> m.get("name") == null ? "" : m.get("name").toString())
                .filter(c -> StringUtils.hasText(c) && !c.contains("全国") && !c.contains("顶级节点") && !c.contains("未知"))
                .toList();

        List<String> industries = companyMapper.selectObjs(new LambdaQueryWrapper<Company>()
                        .select(Company::getIndustry)
                        .isNotNull(Company::getIndustry)
                        .groupBy(Company::getIndustry))
                .stream().map(Object::toString).filter(StringUtils::hasText).toList();

        List<String> categories = jobMapper.selectObjs(new LambdaQueryWrapper<Job>()
                        .select(Job::getCategory)
                        .eq(Job::getAuditStatus, "APPROVED")
                        .isNotNull(Job::getCategory)
                        .groupBy(Job::getCategory))
                .stream().map(Object::toString).filter(StringUtils::hasText).toList();

        List<String> educations = List.of("大专", "本科", "硕士", "博士", "不限");
        List<String> batches = jobMapper.selectObjs(new LambdaQueryWrapper<Job>()
                        .select(Job::getRecruitBatch)
                        .isNotNull(Job::getRecruitBatch)
                        .groupBy(Job::getRecruitBatch))
                .stream().map(Object::toString).filter(StringUtils::hasText).toList();

        List<String> topSkills = jobSkillMapper.selectTopSkills(20);

        return JobFilterOptionsVO.builder()
                .cities(cities)
                .industries(industries)
                .categories(categories)
                .educations(educations)
                .recruitBatches(batches)
                .topSkills(topSkills)
                .build();
    }
}
