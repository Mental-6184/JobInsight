package com.jobinsight.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String BLACKLIST_PREFIX = "jwt:blacklist:";
    public static final String USER_REVOKED_PREFIX = "jwt:user:revoked_before:";

    private final JwtUtil jwtUtil;
    private final StringRedisTemplate stringRedisTemplate;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (StringUtils.hasText(header) && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            try {
                Claims claims = jwtUtil.parseClaims(token);
                String jti = claims.getId();
                Long userId = claims.get("uid", Number.class).longValue();
                boolean revokedByUser = false;
                try {
                    String revokedRaw = stringRedisTemplate.opsForValue().get(USER_REVOKED_PREFIX + userId);
                    if (StringUtils.hasText(revokedRaw) && claims.getIssuedAt() != null) {
                        long revokedBefore = Long.parseLong(revokedRaw);
                        if (claims.getIssuedAt().getTime() < revokedBefore) {
                            revokedByUser = true;
                        }
                    }
                } catch (Exception ignored) {
                    // Redis 不可用时不阻塞正常请求
                }
                if (!jwtUtil.isCurrentBoot(claims)) {
                    log.debug("Rejected JWT from previous backend boot jti={}", jti);
                } else if (revokedByUser) {
                    log.debug("Rejected revoked JWT for userId={} jti={}", userId, jti);
                } else if (StringUtils.hasText(jti) && Boolean.TRUE.equals(stringRedisTemplate.hasKey(BLACKLIST_PREFIX + jti))) {
                    log.debug("Rejected blacklisted JWT jti={}", jti);
                } else {
                    String username = claims.getSubject();
                    @SuppressWarnings("unchecked")
                    List<String> roles = claims.get("roles", List.class);
                    if (roles == null) {
                        roles = Collections.emptyList();
                    }
                    LoginUser principal = new LoginUser(userId, username, "", roles, true);
                    UsernamePasswordAuthenticationToken auth =
                            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
                    auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            } catch (Exception ex) {
                log.debug("Invalid or expired JWT: {}", ex.getMessage());
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }
}
