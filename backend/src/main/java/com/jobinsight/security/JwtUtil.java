package com.jobinsight.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.UUID;

@Component
public class JwtUtil {

    private final SecretKey secretKey;
    private final long expirationMs;
    private final long rememberExpirationMs;
    private final boolean invalidateOnRestart;
    /** 每次后端启动生成唯一实例 ID：当 invalidateOnRestart=true 时重启后旧 JWT 自动失效 */
    private final String bootId = UUID.randomUUID().toString().replace("-", "");

    public JwtUtil(String secret, long expirationMs) {
        this(secret, expirationMs, 604800000L, true);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public JwtUtil(
            @Value("${jobinsight.jwt.secret}") String secret,
            @Value("${jobinsight.jwt.expiration-ms:86400000}") long expirationMs,
            @Value("${jobinsight.jwt.remember-expiration-ms:604800000}") long rememberExpirationMs,
            @Value("${jobinsight.jwt.invalidate-on-restart:true}") boolean invalidateOnRestart) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            byte[] padded = new byte[32];
            System.arraycopy(keyBytes, 0, padded, 0, keyBytes.length);
            keyBytes = padded;
        }
        this.secretKey = Keys.hmacShaKeyFor(keyBytes);
        this.expirationMs = expirationMs;
        this.rememberExpirationMs = rememberExpirationMs;
        this.invalidateOnRestart = invalidateOnRestart;
    }

    public String getBootId() {
        return bootId;
    }

    public boolean isInvalidateOnRestart() {
        return invalidateOnRestart;
    }

    public boolean isCurrentBoot(Claims claims) {
        if (!invalidateOnRestart) {
            return true;
        }
        String tokenBootId = claims.get("bid", String.class);
        return bootId.equals(tokenBootId);
    }

    public String generateToken(Long userId, String username, List<String> roles) {
        return generateToken(userId, username, roles, false);
    }

    public String generateToken(Long userId, String username, List<String> roles, boolean rememberMe) {
        Date now = new Date();
        long ttl = rememberMe ? rememberExpirationMs : expirationMs;
        Date expiry = new Date(now.getTime() + ttl);
        return Jwts.builder()
                .id(UUID.randomUUID().toString().replace("-", ""))
                .subject(username)
                .claim("uid", userId)
                .claim("roles", roles)
                .claim("bid", bootId)
                .issuedAt(now)
                .expiration(expiry)
                .signWith(secretKey)
                .compact();
    }

    public Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public long getRemainingSeconds(Claims claims) {
        Date exp = claims.getExpiration();
        if (exp == null) {
            return 0;
        }
        long diff = (exp.getTime() - System.currentTimeMillis()) / 1000;
        return Math.max(diff, 0);
    }
}
