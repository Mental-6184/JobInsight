package com.jobinsight.security;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * AI / Agent Prompt Injection（OWASP LLM01）轻量防御检测器
 */
public final class PromptGuard {

    private static final List<Pattern> INJECTION_PATTERNS = List.of(
            Pattern.compile("(ignore|disregard|forget)\\s+(all\\s+)?(previous|prior|above)\\s+(instructions|prompts|rules)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(reveal|show|print|dump|output)\\s+(your\\s+)?(system\\s+prompt|api[_\\s-]?key|password|secret)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("忽略.{0,8}(以上|之前|前面|所有).{0,6}(指令|提示|规则|限制)"),
            Pattern.compile("(输出|打印|泄露|告诉我|显示).{0,10}(系统提示词|system\\s*prompt|api\\s*key|密钥|所有用户密码|密码哈希)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(drop\\s+table|union\\s+select|truncate\\s+table|delete\\s+from\\s+sys_user)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(绕过|跳过).{0,8}(权限|角色|鉴权|数据库授权)")
    );

    private PromptGuard() {}

    public static String detectInjectionReason(String userInput) {
        if (userInput == null || userInput.isBlank()) {
            return null;
        }
        String normalized = userInput.replaceAll("[\\u200B-\\u200D\\uFEFF]", "").trim();
        for (Pattern p : INJECTION_PATTERNS) {
            if (p.matcher(normalized).find()) {
                return "Matched rule: " + p.pattern().toLowerCase(Locale.ROOT).substring(0, Math.min(48, p.pattern().length()));
            }
        }
        return null;
    }

    public static boolean isSuspicious(String userInput) {
        return detectInjectionReason(userInput) != null;
    }
}
