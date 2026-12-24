package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jobinsight.common.PageResult;
import com.jobinsight.entity.Company;
import com.jobinsight.entity.Job;
import com.jobinsight.entity.UserFavorite;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.CompanyMapper;
import com.jobinsight.mapper.JobMapper;
import com.jobinsight.mapper.JobSkillMapper;
import com.jobinsight.mapper.UserFavoriteMapper;
import com.jobinsight.vo.JobVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class FavoriteService {

    private final UserFavoriteMapper favoriteMapper;
    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final JobSkillMapper jobSkillMapper;

    public void addFavorite(Long userId, Long jobId) {
        Job job = jobMapper.selectById(jobId);
        if (job == null) {
            throw new BusinessException(404, "岗位不存在");
        }
        Long count = favoriteMapper.selectCount(new LambdaQueryWrapper<UserFavorite>()
                .eq(UserFavorite::getUserId, userId)
                .eq(UserFavorite::getJobId, jobId));
        if (count != null && count > 0) {
            return;
        }
        UserFavorite fav = new UserFavorite();
        fav.setUserId(userId);
        fav.setJobId(jobId);
        favoriteMapper.insert(fav);
    }

    public void removeFavorite(Long userId, Long jobId) {
        favoriteMapper.delete(new LambdaQueryWrapper<UserFavorite>()
                .eq(UserFavorite::getUserId, userId)
                .eq(UserFavorite::getJobId, jobId));
    }

    public PageResult<JobVO> listFavorites(Long userId, int page, int size) {
        Page<UserFavorite> p = favoriteMapper.selectPage(
                new Page<>(Math.max(page, 1), Math.min(size, 50)),
                new LambdaQueryWrapper<UserFavorite>()
                        .eq(UserFavorite::getUserId, userId)
                        .orderByDesc(UserFavorite::getCreatedAt)
        );
        List<JobVO> records = p.getRecords().stream().map(fav -> {
            Job job = jobMapper.selectById(fav.getJobId());
            if (job == null) return null;
            JobVO vo = new JobVO();
            BeanUtils.copyProperties(job, vo);
            Company company = companyMapper.selectById(job.getCompanyId());
            if (company != null) {
                vo.setCompanyName(company.getName());
                vo.setIndustry(company.getIndustry());
            }
            vo.setSkills(jobSkillMapper.selectSkillNamesByJobId(job.getId()));
            return vo;
        }).filter(java.util.Objects::nonNull).toList();

        return new PageResult<>(records, p.getTotal(), p.getCurrent(), p.getSize());
    }
}
