package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.jobinsight.entity.InterviewPost;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.InterviewPostMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
public class InterviewService {

    private final InterviewPostMapper mapper;
    private final SensitiveWordService sensitiveWordService;

    public List<InterviewPost> listPublic(String keyword, String round, String difficulty) {
        LambdaQueryWrapper<InterviewPost> qw = new LambdaQueryWrapper<InterviewPost>()
                .eq(InterviewPost::getStatus, "PUBLISHED")
                .orderByDesc(InterviewPost::getIsOfficial)
                .orderByDesc(InterviewPost::getCreatedAt)
                .orderByDesc(InterviewPost::getId);
        if (StringUtils.hasText(round) && !"ALL".equalsIgnoreCase(round)) {
            qw.eq(InterviewPost::getRound, round.trim());
        }
        if (StringUtils.hasText(difficulty) && !"ALL".equalsIgnoreCase(difficulty)) {
            qw.eq(InterviewPost::getDifficulty, difficulty.trim());
        }
        if (StringUtils.hasText(keyword)) {
            String k = keyword.trim();
            qw.and(w -> w.like(InterviewPost::getCompanyName, k)
                    .or().like(InterviewPost::getRole, k)
                    .or().like(InterviewPost::getQuestions, k));
        }
        return mapper.selectList(qw);
    }

    public List<InterviewPost> listAdmin(String keyword, String status) {
        LambdaQueryWrapper<InterviewPost> qw = new LambdaQueryWrapper<InterviewPost>()
                .orderByDesc(InterviewPost::getCreatedAt)
                .orderByDesc(InterviewPost::getId);
        if (StringUtils.hasText(status) && !"ALL".equalsIgnoreCase(status)) {
            qw.eq(InterviewPost::getStatus, status.trim().toUpperCase());
        }
        if (StringUtils.hasText(keyword)) {
            String k = keyword.trim();
            qw.and(w -> w.like(InterviewPost::getCompanyName, k)
                    .or().like(InterviewPost::getRole, k)
                    .or().like(InterviewPost::getQuestions, k)
                    .or().like(InterviewPost::getAuthor, k));
        }
        return mapper.selectList(qw);
    }

    public InterviewPost create(Long userId, String defaultAuthor, InterviewPost req, boolean isAdmin) {
        if (!StringUtils.hasText(req.getCompanyName()) || !StringUtils.hasText(req.getRole()) || !StringUtils.hasText(req.getQuestions())) {
            throw new BusinessException("请填写企业名称、岗位名称和面试/笔试真题内容");
        }
        if (!isAdmin) {
            sensitiveWordService.assertClean(
                    req.getCompanyName() + " " + req.getRole() + " " + req.getQuestions() + " " + (req.getAdvice() == null ? "" : req.getAdvice()),
                    "面经复盘"
            );
        }
        InterviewPost post = new InterviewPost();
        post.setUserId(userId);
        post.setCompanyName(req.getCompanyName().trim());
        post.setRole(req.getRole().trim());
        post.setRound(StringUtils.hasText(req.getRound()) ? req.getRound().trim() : "一面");
        post.setResult(StringUtils.hasText(req.getResult()) ? req.getResult().trim() : "待通知");
        post.setDifficulty(StringUtils.hasText(req.getDifficulty()) ? req.getDifficulty().trim() : "适中");
        post.setQuestions(req.getQuestions().trim());
        post.setAdvice(StringUtils.hasText(req.getAdvice()) ? req.getAdvice().trim() : "建议结合岗位 JD 提前梳理核心项目亮点与高频八股。");
        post.setAuthor(StringUtils.hasText(req.getAuthor()) ? req.getAuthor().trim() : (StringUtils.hasText(defaultAuthor) ? defaultAuthor : "匿名求职者"));
        post.setLikes(0);
        post.setStatus(isAdmin && StringUtils.hasText(req.getStatus()) ? req.getStatus().trim().toUpperCase() : "PUBLISHED");
        post.setIsOfficial(isAdmin ? (req.getIsOfficial() != null ? req.getIsOfficial() : 1) : 0);
        mapper.insert(post);
        return post;
    }

    public InterviewPost updateAdmin(Long id, InterviewPost req) {
        InterviewPost existing = mapper.selectById(id);
        if (existing == null) {
            throw new BusinessException("面经记录不存在");
        }
        if (StringUtils.hasText(req.getCompanyName())) existing.setCompanyName(req.getCompanyName().trim());
        if (StringUtils.hasText(req.getRole())) existing.setRole(req.getRole().trim());
        if (StringUtils.hasText(req.getRound())) existing.setRound(req.getRound().trim());
        if (StringUtils.hasText(req.getResult())) existing.setResult(req.getResult().trim());
        if (StringUtils.hasText(req.getDifficulty())) existing.setDifficulty(req.getDifficulty().trim());
        if (StringUtils.hasText(req.getQuestions())) existing.setQuestions(req.getQuestions().trim());
        if (req.getAdvice() != null) existing.setAdvice(req.getAdvice().trim());
        if (StringUtils.hasText(req.getAuthor())) existing.setAuthor(req.getAuthor().trim());
        if (StringUtils.hasText(req.getStatus())) existing.setStatus(req.getStatus().trim().toUpperCase());
        if (req.getIsOfficial() != null) existing.setIsOfficial(req.getIsOfficial());
        mapper.updateById(existing);
        return existing;
    }

    public InterviewPost toggleLike(Long id, boolean liked) {
        InterviewPost existing = mapper.selectById(id);
        if (existing == null) {
            throw new BusinessException("面经记录不存在");
        }
        int delta = liked ? 1 : -1;
        mapper.update(null, new LambdaUpdateWrapper<InterviewPost>()
                .eq(InterviewPost::getId, id)
                .setSql("likes = GREATEST(0, likes + " + delta + ")"));
        return mapper.selectById(id);
    }

    public void deleteByUser(Long id, Long currentUserId, boolean privileged) {
        InterviewPost existing = mapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(404, "面经记录不存在");
        }
        boolean isOwner = existing.getUserId() != null && existing.getUserId().equals(currentUserId);
        if (!isOwner && !privileged) {
            throw new BusinessException(403, "仅可删除本人发布的面经记录");
        }
        mapper.deleteById(id);
    }

    public void deleteAdmin(Long id) {
        mapper.deleteById(id);
    }
}
