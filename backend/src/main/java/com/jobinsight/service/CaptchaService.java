package com.jobinsight.service;

import com.jobinsight.exception.BusinessException;
import com.jobinsight.vo.CaptchaVO;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 服务端图形验证码服务（无外部 AWT/字体依赖，纯矢量 SVG 输出）：
 * - 生成 4 位去歧义随机字符（排除 0/O/1/I/L）并渲染为带干扰线、噪点与旋转抖动的 SVG；
 * - 优先存储于 Redis（5 分钟过期、校验一次即销毁防重放），Redis 短暂不可用时自动降级到内存缓存。
 */
@Service
@RequiredArgsConstructor
public class CaptchaService {

    private static final String CAPTCHA_PREFIX = "auth:captcha:";
    private static final long TTL_SECONDS = 300L;
    private static final int CODE_LENGTH = 4;
    private static final char[] CHARSET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private static final String[] INK_PALETTE = {
            "#141413", "#C96442", "#0F766E", "#1D4ED8", "#4F46E5", "#5E5D59"
    };
    private static final int MAX_LOCAL_CACHE_SIZE = 5000;

    private final SecureRandom random = new SecureRandom();
    private final Map<String, LocalEntry> localFallback = new ConcurrentHashMap<>();
    private final StringRedisTemplate stringRedisTemplate;

    private record LocalEntry(String code, long expireAtMs) {}

    public CaptchaVO generate() {
        String captchaId = UUID.randomUUID().toString().replace("-", "");
        String code = randomCode(CODE_LENGTH);
        storeCode(captchaId, code);
        String svg = renderSvg(code);
        String encoded = Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));
        return CaptchaVO.builder()
                .captchaId(captchaId)
                .imageDataUrl("data:image/svg+xml;base64," + encoded)
                .expiresInSeconds(TTL_SECONDS)
                .build();
    }

    public void verifyAndConsume(String captchaId, String inputCode) {
        if (!StringUtils.hasText(captchaId) || !StringUtils.hasText(inputCode)) {
            throw new BusinessException(400, "请输入图形验证码");
        }
        String cleanId = captchaId.trim();
        String expected = consumeCode(cleanId);
        if (!StringUtils.hasText(expected)) {
            throw new BusinessException(400, "图形验证码已过期，请点击图片刷新后重试");
        }
        if (!expected.equalsIgnoreCase(inputCode.trim())) {
            throw new BusinessException(400, "图形验证码错误，请重新输入");
        }
    }

    private void storeCode(String captchaId, String code) {
        String key = CAPTCHA_PREFIX + captchaId;
        try {
            stringRedisTemplate.opsForValue().set(key, code, TTL_SECONDS, TimeUnit.SECONDS);
            return;
        } catch (Exception ignored) {
            // Redis 不可用时降级到内存存储
        }
        pruneLocalFallback();
        localFallback.put(captchaId, new LocalEntry(code, System.currentTimeMillis() + TTL_SECONDS * 1000L));
    }

    private String consumeCode(String captchaId) {
        String key = CAPTCHA_PREFIX + captchaId;
        try {
            String value = stringRedisTemplate.opsForValue().getAndDelete(key);
            if (value != null) {
                return value;
            }
            // Redis 正常返回 null 说明不存在或已过期；但仍兜底检查是否来自短暂降级期间的内存写入
        } catch (Exception ignored) {
            // Redis 不可用时从内存兜底读取并立即删除
        }
        LocalEntry entry = localFallback.remove(captchaId);
        if (entry == null || entry.expireAtMs() < System.currentTimeMillis()) {
            return null;
        }
        return entry.code();
    }

    private void pruneLocalFallback() {
        long now = System.currentTimeMillis();
        if (localFallback.size() >= MAX_LOCAL_CACHE_SIZE) {
            localFallback.entrySet().removeIf(e -> e.getValue().expireAtMs() < now);
            if (localFallback.size() >= MAX_LOCAL_CACHE_SIZE) {
                localFallback.clear();
            }
        }
    }

    private String randomCode(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(CHARSET[random.nextInt(CHARSET.length)]);
        }
        return sb.toString();
    }

    private String renderSvg(String code) {
        int width = 128;
        int height = 44;
        StringBuilder sb = new StringBuilder(1024);
        sb.append("<svg xmlns='http://www.w3.org/2000/svg' width='").append(width)
                .append("' height='").append(height)
                .append("' viewBox='0 0 ").append(width).append(' ').append(height).append("'>");
        sb.append("<defs><linearGradient id='bg' x1='0' y1='0' x2='1' y2='1'>")
                .append("<stop offset='0%' stop-color='#F7F4ED'/>")
                .append("<stop offset='100%' stop-color='#ECE8DE'/>")
                .append("</linearGradient></defs>");
        sb.append("<rect width='").append(width).append("' height='").append(height)
                .append("' rx='8' fill='url(#bg)'/>");

        // 柔和干扰曲线
        for (int i = 0; i < 4; i++) {
            int x1 = random.nextInt(24);
            int y1 = 6 + random.nextInt(height - 12);
            int cx1 = 28 + random.nextInt(32);
            int cy1 = random.nextInt(height);
            int cx2 = 66 + random.nextInt(34);
            int cy2 = random.nextInt(height);
            int x2 = width - random.nextInt(22);
            int y2 = 6 + random.nextInt(height - 12);
            String stroke = INK_PALETTE[random.nextInt(INK_PALETTE.length)];
            sb.append("<path d='M").append(x1).append(' ').append(y1)
                    .append(" C").append(cx1).append(' ').append(cy1).append(',')
                    .append(cx2).append(' ').append(cy2).append(',')
                    .append(x2).append(' ').append(y2)
                    .append("' stroke='").append(stroke)
                    .append("' stroke-opacity='0.26' stroke-width='1.3' fill='none'/>");
        }

        // 少量干扰圆点
        for (int i = 0; i < 24; i++) {
            int cx = 4 + random.nextInt(width - 8);
            int cy = 4 + random.nextInt(height - 8);
            double r = 0.8 + random.nextDouble() * 1.1;
            String color = INK_PALETTE[random.nextInt(INK_PALETTE.length)];
            sb.append("<circle cx='").append(cx).append("' cy='").append(cy)
                    .append("' r='").append(String.format("%.1f", r))
                    .append("' fill='").append(color).append("' fill-opacity='0.22'/>");
        }

        // 字符渲染（错落位置、轻微旋转、大小变化）
        int startX = 20;
        int step = 27;
        for (int i = 0; i < code.length(); i++) {
            char ch = code.charAt(i);
            int x = startX + i * step + (random.nextInt(7) - 3);
            int y = 29 + (random.nextInt(7) - 3);
            int rotate = random.nextInt(34) - 17;
            int fontSize = 21 + random.nextInt(5);
            String fill = INK_PALETTE[random.nextInt(INK_PALETTE.length)];
            sb.append("<text x='").append(x).append("' y='").append(y)
                    .append("' transform='rotate(").append(rotate).append(' ').append(x).append(' ').append(y).append(")'")
                    .append(" font-family='Consolas, Menlo, monospace'")
                    .append(" font-size='").append(fontSize).append("'")
                    .append(" font-weight='700'")
                    .append(" text-anchor='middle'")
                    .append(" fill='").append(fill).append("'>")
                    .append(ch)
                    .append("</text>");
        }

        sb.append("</svg>");
        return sb.toString();
    }
}
