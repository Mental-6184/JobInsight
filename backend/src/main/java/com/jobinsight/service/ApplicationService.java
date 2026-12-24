package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.dto.ApplicationCreateDTO;
import com.jobinsight.dto.ApplicationUpdateDTO;
import com.jobinsight.entity.Company;
import com.jobinsight.entity.Job;
import com.jobinsight.entity.JobApplication;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.CompanyMapper;
import com.jobinsight.mapper.JobApplicationMapper;
import com.jobinsight.mapper.JobMapper;
import com.jobinsight.vo.ApplicationVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ApplicationService {

    private static final Set<String> VALID_STATUSES = Set.of(
            "TO_APPLY", "APPLIED", "WRITTEN_TEST", "INTERVIEW", "OFFER", "REJECTED", "CLOSED"
    );

    private final JobApplicationMapper applicationMapper;
    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;

    public ApplicationVO create(Long userId, ApplicationCreateDTO dto) {
        Job job = jobMapper.selectById(dto.getJobId());
        if (job == null) {
            throw new BusinessException(404, "岗位不存在");
        }
        String status = validateStatus(dto.getStatus());
        JobApplication existing = applicationMapper.selectOne(new LambdaQueryWrapper<JobApplication>()
                .eq(JobApplication::getUserId, userId)
                .eq(JobApplication::getJobId, dto.getJobId())
                .last("LIMIT 1"));
        LocalDateTime now = LocalDateTime.now();
        if (existing != null) {
            existing.setStatus(status);
            existing.setNotes(dto.getNotes());
            existing.setStatusUpdatedAt(now);
            if ("APPLIED".equals(status) && existing.getAppliedAt() == null) {
                existing.setAppliedAt(now);
            }
            applicationMapper.updateById(existing);
            return toVO(existing);
        }

        JobApplication app = new JobApplication();
        app.setUserId(userId);
        app.setJobId(dto.getJobId());
        app.setStatus(status);
        app.setNotes(dto.getNotes());
        app.setStatusUpdatedAt(now);
        if (!"TO_APPLY".equals(status)) {
            app.setAppliedAt(now);
        }
        applicationMapper.insert(app);
        return toVO(app);
    }

    public List<ApplicationVO> listByUser(Long userId, String status) {
        LambdaQueryWrapper<JobApplication> wrapper = new LambdaQueryWrapper<JobApplication>()
                .eq(JobApplication::getUserId, userId)
                .orderByDesc(JobApplication::getStatusUpdatedAt);
        if (StringUtils.hasText(status)) {
            wrapper.eq(JobApplication::getStatus, status.trim());
        }
        return applicationMapper.selectList(wrapper).stream().map(this::toVO).toList();
    }

    public ApplicationVO update(Long userId, Long id, ApplicationUpdateDTO dto) {
        JobApplication app = applicationMapper.selectById(id);
        if (app == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        if (!app.getUserId().equals(userId)) {
            throw new BusinessException(403, "无权操作他人投递记录");
        }
        String status = validateStatus(dto.getStatus());
        app.setStatus(status);
        if (dto.getNotes() != null) {
            app.setNotes(dto.getNotes());
        }
        app.setStatusUpdatedAt(LocalDateTime.now());
        if ("APPLIED".equals(status) && app.getAppliedAt() == null) {
            app.setAppliedAt(LocalDateTime.now());
        }
        applicationMapper.updateById(app);
        return toVO(app);
    }

    public void delete(Long userId, Long id) {
        JobApplication app = applicationMapper.selectById(id);
        if (app == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        if (!app.getUserId().equals(userId)) {
            throw new BusinessException(403, "无权删除他人投递记录");
        }
        applicationMapper.deleteById(id);
    }

    private String validateStatus(String status) {
        String s = StringUtils.hasText(status) ? status.trim().toUpperCase() : "TO_APPLY";
        if (!VALID_STATUSES.contains(s)) {
            throw new BusinessException("非法的投递状态: " + s);
        }
        return s;
    }

    private ApplicationVO toVO(JobApplication app) {
        ApplicationVO vo = new ApplicationVO();
        vo.setId(app.getId());
        vo.setJobId(app.getJobId());
        vo.setStatus(app.getStatus());
        vo.setNotes(app.getNotes());
        vo.setAppliedAt(app.getAppliedAt());
        vo.setStatusUpdatedAt(app.getStatusUpdatedAt());
        Job job = jobMapper.selectById(app.getJobId());
        if (job != null) {
            vo.setJobTitle(job.getTitle());
            vo.setCity(job.getCity());
            vo.setSalaryRaw(job.getSalaryRaw());
            vo.setApplyUrl(job.getApplyUrl());
            Company c = companyMapper.selectById(job.getCompanyId());
            if (c != null) {
                vo.setCompanyName(c.getName());
            }
        }
        return vo;
    }
}
