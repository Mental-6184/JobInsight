package com.jobinsight.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.common.Result;
import com.jobinsight.entity.UserWorkspaceDoc;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.UserWorkspaceDocMapper;
import com.jobinsight.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Tag(name = "个人工作台云端存档", description = "多版本简历、Offer对比方案与新手引导状态的跨设备云端同步")
@RestController
@RequestMapping("/api/v1/workspace-docs")
@RequiredArgsConstructor
public class WorkspaceDocController {

    private static final Set<String> ALLOWED_TYPES = Set.of("RESUME_STUDIO", "OFFER_COMPARE", "ONBOARDING");
    private static final int MAX_CONTENT_LENGTH = 500_000;

    private final UserWorkspaceDocMapper docMapper;

    @Operation(summary = "读取指定类型的云端存档")
    @GetMapping("/{docType}")
    public Result<Map<String, Object>> getDoc(@PathVariable String docType) {
        String type = normalizeType(docType);
        Long userId = SecurityUtils.getCurrentUserId();
        UserWorkspaceDoc doc = docMapper.selectOne(new LambdaQueryWrapper<UserWorkspaceDoc>()
                .eq(UserWorkspaceDoc::getUserId, userId)
                .eq(UserWorkspaceDoc::getDocType, type));
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("docType", type);
        resp.put("contentJson", doc != null ? doc.getContentJson() : null);
        resp.put("updatedAt", doc != null ? doc.getUpdatedAt() : null);
        return Result.success(resp);
    }

    @Operation(summary = "保存指定类型的云端存档")
    @PutMapping("/{docType}")
    public Result<Void> saveDoc(@PathVariable String docType, @RequestBody Map<String, String> body) {
        String type = normalizeType(docType);
        String contentJson = body != null ? body.get("contentJson") : null;
        if (contentJson == null) {
            throw new BusinessException("存档内容不能为空");
        }
        if (contentJson.length() > MAX_CONTENT_LENGTH) {
            throw new BusinessException("存档数据超出大小限制");
        }
        Long userId = SecurityUtils.getCurrentUserId();
        UserWorkspaceDoc existing = docMapper.selectOne(new LambdaQueryWrapper<UserWorkspaceDoc>()
                .eq(UserWorkspaceDoc::getUserId, userId)
                .eq(UserWorkspaceDoc::getDocType, type));
        if (existing == null) {
            UserWorkspaceDoc doc = new UserWorkspaceDoc();
            doc.setUserId(userId);
            doc.setDocType(type);
            doc.setContentJson(contentJson);
            docMapper.insert(doc);
        } else {
            existing.setContentJson(contentJson);
            docMapper.updateById(existing);
        }
        return Result.success();
    }

    private String normalizeType(String raw) {
        String upper = raw == null ? "" : raw.trim().toUpperCase();
        if (!ALLOWED_TYPES.contains(upper)) {
            throw new BusinessException("不支持的存档类型: " + raw);
        }
        return upper;
    }
}
