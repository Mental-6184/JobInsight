package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.SensitiveWord;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.SensitiveWordMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 统一用户内容敏感词校验服务（仅作用于用户侧发布内容：深夜树洞、面经复盘、聊天广场、私聊消息与用户昵称）。
 * 管理员系统公告不受拦截限制。
 */
@Service
@RequiredArgsConstructor
public class SensitiveWordService {

    private final SensitiveWordMapper sensitiveWordMapper;

    public List<String> findHits(String text) {
        if (!StringUtils.hasText(text)) {
            return List.of();
        }
        List<SensitiveWord> words = sensitiveWordMapper.selectList(
                new LambdaQueryWrapper<SensitiveWord>().eq(SensitiveWord::getEnabled, 1));
        if (words == null || words.isEmpty()) {
            return List.of();
        }
        String normalized = normalize(text);
        List<String> hits = new ArrayList<>();
        for (SensitiveWord sw : words) {
            if (!StringUtils.hasText(sw.getWord())) {
                continue;
            }
            String token = normalize(sw.getWord());
            if (!token.isEmpty() && normalized.contains(token)) {
                hits.add(sw.getWord().trim());
            }
        }
        return hits;
    }

    public void assertClean(String text, String sceneLabel) {
        List<String> hits = findHits(text);
        if (!hits.isEmpty()) {
            String scene = StringUtils.hasText(sceneLabel) ? sceneLabel : "内容";
            throw new BusinessException(400, scene + "包含敏感或违规词汇，请修改后再发布");
        }
    }

    /**
     * 去除空白与常见零宽分隔符，防止通过插空格绕过敏感词匹配
     */
    private String normalize(String s) {
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\u200B-\\u200D\\uFEFF·•_*\\-]+", "");
    }
}
