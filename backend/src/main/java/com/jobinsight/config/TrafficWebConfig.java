package com.jobinsight.config;

import com.jobinsight.security.LoginUser;
import com.jobinsight.service.TrafficMetricsService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 业务 API 流量、响应耗时、错误率及在线活跃用户采集拦截器。
 * 排除监控轮询、健康检查、页面访问信标与静态文件流，确保统计真实无噪声。
 */
@Configuration
@RequiredArgsConstructor
public class TrafficWebConfig implements WebMvcConfigurer {

    private final TrafficMetricsService trafficMetricsService;

    private static final String START_NS_ATTR = "ji.traffic.startNs";

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                request.setAttribute(START_NS_ATTR, System.nanoTime());
                return true;
            }

            @Override
            public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
                Object startObj = request.getAttribute(START_NS_ATTR);
                long latencyMs = startObj instanceof Long s
                        ? Math.max(0L, (System.nanoTime() - s) / 1_000_000L)
                        : 0L;
                int status = ex != null && response.getStatus() < 400 ? 500 : response.getStatus();
                Long userId = null;
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof LoginUser lu) {
                    userId = lu.getUserId();
                }
                trafficMetricsService.recordApiRequest(request, status, latencyMs, userId);
            }
        })
                .addPathPatterns("/api/**")
                .excludePathPatterns(
                        "/api/v1/health",
                        "/api/v1/stats/visit",
                        "/api/v1/admin/monitor/**",
                        "/api/v1/music/files/**",
                        "/api/v1/community/files/**"
                );
    }
}
