package com.jobinsight.security;

import com.jobinsight.exception.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.concurrent.TimeUnit;

/**
 * 基于 Redis 的接口访问频率限制切面
 */
@Aspect
@Component
@RequiredArgsConstructor
public class RateLimitAspect {

    private final StringRedisTemplate stringRedisTemplate;

    @Around("@annotation(rateLimit)")
    public Object around(ProceedingJoinPoint joinPoint, RateLimit rateLimit) throws Throwable {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            HttpServletRequest request = attrs.getRequest();
            String ip = getClientIp(request);
            String key = rateLimit.keyPrefix() + ":" + request.getRequestURI() + ":" + ip;
            try {
                Long count = stringRedisTemplate.opsForValue().increment(key);
                if (count != null && count == 1L) {
                    stringRedisTemplate.expire(key, rateLimit.windowSeconds(), TimeUnit.SECONDS);
                }
                if (count != null && count > rateLimit.maxRequests()) {
                    throw new BusinessException(429, "请求过于频繁，请稍后再试");
                }
            } catch (BusinessException ex) {
                throw ex;
            } catch (Exception ignored) {
                // Redis 异常时不阻塞正常业务
            }
        }
        return joinPoint.proceed();
    }

    public static String getClientIp(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        // 仅当直连来源是本机或 Docker/内网反向代理时，才信任代理写入的 X-Real-IP / X-Forwarded-For
        if (isTrustedProxy(remoteAddr)) {
            String realIp = request.getHeader("X-Real-IP");
            if (realIp != null && !realIp.isBlank()) {
                return realIp.trim();
            }
            String xff = request.getHeader("X-Forwarded-For");
            if (xff != null && !xff.isBlank()) {
                return xff.split(",")[0].trim();
            }
        }
        return remoteAddr != null ? remoteAddr : "unknown";
    }

    private static boolean isTrustedProxy(String ip) {
        if (ip == null || ip.isBlank()) {
            return false;
        }
        return "127.0.0.1".equals(ip)
                || "0:0:0:0:0:0:0:1".equals(ip)
                || "::1".equals(ip)
                || ip.startsWith("10.")
                || ip.startsWith("192.168.")
                || ip.matches("^172\\.(1[6-9]|2\\d|3[0-1])\\..*");
    }
}
