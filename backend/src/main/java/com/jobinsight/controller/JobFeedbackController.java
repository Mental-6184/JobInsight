package com.jobinsight.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.common.Result;
import com.jobinsight.entity.JobFeedback;
import com.jobinsight.entity.Notification;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.JobFeedbackMapper;
import com.jobinsight.mapper.NotificationMapper;
import com.jobinsight.security.RateLimit;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.SensitiveWordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Tag(name = "岗位纠错与用户反馈", description = "岗位链接失效/停招纠错与全站建议反馈")
@RestController
@RequiredArgsConstructor
public class JobFeedbackController {

    private final JobFeedbackMapper feedbackMapper;
    private final NotificationMapper notificationMapper;
    private final SensitiveWordService sensitiveWordService;

    @Operation(summary = "提交岗位纠错或意见反馈")
    @RateLimit(maxRequests = 10, windowSeconds = 60, keyPrefix = "rl:feedback")
    @PostMapping("/api/v1/feedbacks")
    public Result<JobFeedback> submit(@RequestBody JobFeedback req) {
        if (!StringUtils.hasText(req.getContent())) {
            throw new BusinessException("请填写具体的纠错或反馈说明");
        }
        sensitiveWordService.assertClean(req.getContent(), "反馈内容");
        JobFeedback item = new JobFeedback();
        item.setUserId(SecurityUtils.getCurrentUserId());
        item.setUsername(SecurityUtils.getCurrentUser().getUsername());
        item.setJobId(req.getJobId());
        item.setJobTitle(StringUtils.hasText(req.getJobTitle()) ? req.getJobTitle().trim() : null);
        item.setCompanyName(StringUtils.hasText(req.getCompanyName()) ? req.getCompanyName().trim() : null);
        item.setFeedbackType(StringUtils.hasText(req.getFeedbackType()) ? req.getFeedbackType().trim().toUpperCase() : "SUGGESTION");
        item.setContent(req.getContent().trim());
        item.setStatus("PENDING");
        feedbackMapper.insert(item);
        return Result.success(item);
    }

    @Operation(summary = "后台查看反馈列表")
    @GetMapping("/api/v1/admin/feedbacks")
    public Result<List<JobFeedback>> listAdmin(@RequestParam(required = false) String status) {
        LambdaQueryWrapper<JobFeedback> qw = new LambdaQueryWrapper<JobFeedback>()
                .orderByDesc(JobFeedback::getCreatedAt)
                .orderByDesc(JobFeedback::getId);
        if (StringUtils.hasText(status) && !"ALL".equalsIgnoreCase(status)) {
            qw.eq(JobFeedback::getStatus, status.trim().toUpperCase());
        }
        return Result.success(feedbackMapper.selectList(qw));
    }

    @Operation(summary = "后台处理反馈并回执用户")
    @PutMapping("/api/v1/admin/feedbacks/{id}")
    public Result<JobFeedback> handle(@PathVariable Long id, @RequestBody Map<String, String> body) {
        JobFeedback item = feedbackMapper.selectById(id);
        if (item == null) {
            throw new BusinessException("反馈记录不存在");
        }
        String nextStatus = body != null && StringUtils.hasText(body.get("status"))
                ? body.get("status").trim().toUpperCase()
                : "RESOLVED";
        String reply = body != null && body.get("adminReply") != null ? body.get("adminReply").trim() : "";
        item.setStatus(nextStatus);
        item.setAdminReply(reply);
        item.setHandledBy(SecurityUtils.getCurrentUserId());
        item.setHandledAt(LocalDateTime.now());
        feedbackMapper.updateById(item);

        if (item.getUserId() != null && "RESOLVED".equals(nextStatus)) {
            Notification n = new Notification();
            n.setUserId(item.getUserId());
            n.setJobId(item.getJobId());
            n.setChannel("SITE");
            n.setSendStatus("SENT");
            n.setTitle("你的岗位纠错/反馈已处理");
            n.setContent("感谢反馈！" + (StringUtils.hasText(reply) ? "运营回复：" + reply : "我们已核实并更新了相关信息。"));
            n.setIsRead(0);
            notificationMapper.insert(n);
        }
        return Result.success(item);
    }
}
