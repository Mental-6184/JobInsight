package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.service.SensitiveWordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Tag(name = "内容安全校验", description = "供面经复盘等用户发布内容调用的敏感词实时校验")
@RestController
@RequestMapping("/api/v1/content")
@RequiredArgsConstructor
public class ContentCheckController {

    private final SensitiveWordService sensitiveWordService;

    @Operation(summary = "校验用户提交文本是否触发敏感词")
    @PostMapping("/check")
    public Result<Map<String, Object>> check(@RequestBody Map<String, String> body) {
        String text = body.getOrDefault("text", "");
        List<String> hits = sensitiveWordService.findHits(text);
        return Result.success(Map.of(
                "clean", hits.isEmpty(),
                "hitCount", hits.size()
        ));
    }
}
