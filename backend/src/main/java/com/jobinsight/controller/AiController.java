package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.dto.AiMatchRequest;
import com.jobinsight.dto.AiQaRequest;
import com.jobinsight.security.LoginUser;
import com.jobinsight.security.RateLimit;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.ai.AiMatchService;
import com.jobinsight.vo.AiMatchVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@Tag(name = "AI 智能匹配与问答", description = "可解释岗位匹配评分、多Agent工作台、SSE流式诊断与真实岗位库RAG问答")
@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
public class AiController {

    private final AiMatchService aiMatchService;

    @Operation(summary = "获取当前用户可用的 AI 模型、Agent 权限与个人上下文")
    @GetMapping("/workspace")
    public Result<Map<String, Object>> workspace() {
        LoginUser user = SecurityUtils.getCurrentUser();
        List<String> roles = user.getRoles() != null ? user.getRoles() : List.of("ROLE_USER");
        return Result.success(aiMatchService.getWorkspaceInfo(user.getUserId(), roles));
    }

    @Operation(summary = "计算个人与岗位的可解释匹配分")
    @PostMapping("/match/{jobId}")
    public Result<AiMatchVO> match(@PathVariable Long jobId, @RequestBody(required = false) AiMatchRequest req) {
        return Result.success(aiMatchService.calculateMatch(SecurityUtils.getCurrentUserId(), jobId, req));
    }

    @Operation(summary = "SSE 流式岗位匹配诊断")
    @RateLimit(maxRequests = 15, windowSeconds = 60, keyPrefix = "rl:ai:diagnose")
    @PostMapping(value = "/match/{jobId}/diagnose", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter diagnose(@PathVariable Long jobId, @RequestBody(required = false) AiMatchRequest req) {
        return aiMatchService.streamDiagnose(SecurityUtils.getCurrentUserId(), jobId, req);
    }

    @Operation(summary = "SSE 流式多 Agent 校招 RAG 问答")
    @RateLimit(maxRequests = 20, windowSeconds = 60, keyPrefix = "rl:ai:qa")
    @PostMapping(value = "/qa/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter qa(@Valid @RequestBody AiQaRequest req) {
        LoginUser user = SecurityUtils.getCurrentUser();
        List<String> roles = user.getRoles() != null ? user.getRoles() : List.of("ROLE_USER");
        return aiMatchService.streamRagQa(user.getUserId(), roles, req);
    }
}
