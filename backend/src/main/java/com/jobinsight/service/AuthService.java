package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.dto.LoginRequest;
import com.jobinsight.dto.PasswordResetConfirmRequest;
import com.jobinsight.dto.RegisterRequest;
import com.jobinsight.entity.*;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.*;
import com.jobinsight.security.JwtAuthenticationFilter;
import com.jobinsight.security.JwtUtil;
import com.jobinsight.vo.LoginVO;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysMenuMapper menuMapper;
    private final UserProfileMapper profileMapper;
    private final UserPreferenceMapper preferenceMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final StringRedisTemplate stringRedisTemplate;
    private final AuditLogService auditLogService;
    private final MailSenderService mailSenderService;
    private final Environment environment;

    private static final String LOGIN_FAIL_PREFIX = "auth:login:fail:";
    private static final String RESET_CODE_PREFIX = "auth:reset:code:";
    private static final String RESET_COOL_PREFIX = "auth:reset:cool:";
    private static final int MAX_LOGIN_FAILURES = 5;
    private static final long LOCK_MINUTES = 15L;
    private static final SecureRandom RANDOM = new SecureRandom();

    @Transactional(rollbackFor = Exception.class)
    public void register(RegisterRequest req) {
        Long count = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, req.getUsername()));
        if (count != null && count > 0) {
            throw new BusinessException("用户名已存在");
        }
        if (StringUtils.hasText(req.getEmail())) {
            Long emailCount = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                    .eq(SysUser::getEmail, req.getEmail()));
            if (emailCount != null && emailCount > 0) {
                throw new BusinessException("该邮箱已被注册");
            }
        }

        SysUser user = new SysUser();
        user.setUsername(req.getUsername().trim());
        user.setPasswordHash(passwordEncoder.encode(req.getPassword()));
        user.setNickname(StringUtils.hasText(req.getNickname()) ? req.getNickname().trim() : req.getUsername().trim());
        user.setEmail(StringUtils.hasText(req.getEmail()) ? req.getEmail().trim() : null);
        user.setStatus(1);
        userMapper.insert(user);

        SysRole userRole = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>()
                .eq(SysRole::getRoleCode, "ROLE_USER"));
        if (userRole != null) {
            SysUserRole ur = new SysUserRole();
            ur.setUserId(user.getId());
            ur.setRoleId(userRole.getId());
            userRoleMapper.insert(ur);
        }

        UserProfile profile = new UserProfile();
        profile.setUserId(user.getId());
        profileMapper.insert(profile);

        UserPreference pref = new UserPreference();
        pref.setUserId(user.getId());
        preferenceMapper.insert(pref);
    }

    public LoginVO login(LoginRequest req) {
        String username = req.getUsername().trim();
        String failKey = LOGIN_FAIL_PREFIX + username.toLowerCase();
        String failRaw = null;
        try {
            failRaw = stringRedisTemplate.opsForValue().get(failKey);
        } catch (Exception ignored) {
            // Redis 短暂不可用时不阻塞正常登录
        }
        int fails = 0;
        if (StringUtils.hasText(failRaw)) {
            try { fails = Integer.parseInt(failRaw); } catch (NumberFormatException ignored) {}
        }
        if (fails >= MAX_LOGIN_FAILURES) {
            auditLogService.record("AUTH", "LOGIN_LOCKED", "sys_user", username,
                    "Consecutive failures reached " + fails, "BLOCKED");
            throw new BusinessException(429, "密码连续错误次数过多，账号已临时锁定 " + LOCK_MINUTES + " 分钟，请稍后再试");
        }

        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, username));
        if (user == null || !passwordEncoder.matches(req.getPassword(), user.getPasswordHash())) {
            try {
                Long nextFails = stringRedisTemplate.opsForValue().increment(failKey);
                if (nextFails != null && nextFails == 1L) {
                    stringRedisTemplate.expire(failKey, LOCK_MINUTES, TimeUnit.MINUTES);
                }
                if (nextFails != null && nextFails >= MAX_LOGIN_FAILURES) {
                    stringRedisTemplate.expire(failKey, LOCK_MINUTES, TimeUnit.MINUTES);
                    auditLogService.record("AUTH", "LOGIN_LOCKED", "sys_user", username,
                            "Account locked after " + nextFails + " failed attempts", "BLOCKED");
                }
            } catch (Exception ignored) {}
            throw new BusinessException(401, "用户名或密码错误");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BusinessException(403, "账号已被禁用，请联系管理员");
        }
        try {
            stringRedisTemplate.delete(failKey);
        } catch (Exception ignored) {}

        List<String> roles = roleMapper.selectRolesByUserId(user.getId())
                .stream().map(SysRole::getRoleCode).toList();
        List<String> permissions = menuMapper.selectMenusByUserId(user.getId())
                .stream().map(SysMenu::getPermissionCode).filter(StringUtils::hasText).toList();

        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), roles, Boolean.TRUE.equals(req.getRememberMe()));
        return LoginVO.builder()
                .token(token)
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .avatar(user.getAvatar())
                .roles(roles)
                .permissions(permissions)
                .build();
    }

    public void logout(String bearerHeader) {
        if (!StringUtils.hasText(bearerHeader) || !bearerHeader.startsWith("Bearer ")) {
            return;
        }
        String token = bearerHeader.substring(7).trim();
        try {
            Claims claims = jwtUtil.parseClaims(token);
            String jti = claims.getId();
            long remaining = jwtUtil.getRemainingSeconds(claims);
            if (StringUtils.hasText(jti) && remaining > 0) {
                stringRedisTemplate.opsForValue().set(
                        JwtAuthenticationFilter.BLACKLIST_PREFIX + jti,
                        "1",
                        remaining,
                        TimeUnit.SECONDS
                );
            }
        } catch (Exception ignored) {
            // token already invalid or expired
        }
    }

    public Map<String, Object> sendPasswordResetCode(String accountRaw) {
        String account = accountRaw == null ? "" : accountRaw.trim();
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, account)
                .or().eq(SysUser::getEmail, account)
                .last("LIMIT 1"));
        if (user == null) {
            throw new BusinessException("未找到该用户名或邮箱对应的账号");
        }
        if (!StringUtils.hasText(user.getEmail())) {
            throw new BusinessException("该账号未绑定邮箱，请联系管理员在后台为您重置密码");
        }
        String coolKey = RESET_COOL_PREFIX + user.getId();
        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(coolKey))) {
            throw new BusinessException(429, "验证码发送过于频繁，请 60 秒后再试");
        }

        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        stringRedisTemplate.opsForValue().set(RESET_CODE_PREFIX + user.getId(), code, 10, TimeUnit.MINUTES);
        stringRedisTemplate.opsForValue().set(coolKey, "1", 60, TimeUnit.SECONDS);

        boolean sent = mailSenderService.sendPlainText(
                user.getEmail(),
                "【JobInsight 职析】密码重置验证码",
                "您好，" + (StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername())
                        + "：\n\n您正在申请重置 JobInsight 账号密码，本次 6 位验证码为：" + code
                        + "\n验证码 10 分钟内有效，如非本人操作请忽略本邮件。"
        );

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("maskedEmail", maskEmail(user.getEmail()));
        res.put("mailSent", sent);
        boolean isProd = Arrays.asList(environment.getActiveProfiles()).contains("prod");
        if (!sent) {
            if (isProd) {
                throw new BusinessException("服务器暂未开启邮件服务，请联系管理员在后台为您重置密码");
            }
            res.put("devHintCode", code);
        }
        auditLogService.record("AUTH", "PASSWORD_RESET_SEND", "sys_user", String.valueOf(user.getId()),
                "Reset code issued for " + user.getUsername(), "SUCCESS");
        return res;
    }

    @Transactional(rollbackFor = Exception.class)
    public void confirmPasswordReset(PasswordResetConfirmRequest req) {
        String account = req.getAccount().trim();
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, account)
                .or().eq(SysUser::getEmail, account)
                .last("LIMIT 1"));
        if (user == null) {
            throw new BusinessException("账号不存在或验证码已过期");
        }
        String key = RESET_CODE_PREFIX + user.getId();
        String expected = stringRedisTemplate.opsForValue().get(key);
        if (!StringUtils.hasText(expected) || !expected.equalsIgnoreCase(req.getCode().trim())) {
            throw new BusinessException("邮箱验证码错误或已过期，请重新获取");
        }
        user.setPasswordHash(passwordEncoder.encode(req.getNewPassword()));
        userMapper.updateById(user);
        stringRedisTemplate.delete(key);
        stringRedisTemplate.delete(LOGIN_FAIL_PREFIX + user.getUsername().toLowerCase());
        // 立即吊销该用户所有历史在线会话
        stringRedisTemplate.opsForValue().set(
                JwtAuthenticationFilter.USER_REVOKED_PREFIX + user.getId(),
                String.valueOf(System.currentTimeMillis()),
                7,
                TimeUnit.DAYS
        );
        auditLogService.record("AUTH", "PASSWORD_RESET_CONFIRM", "sys_user", String.valueOf(user.getId()),
                "Password reset succeeded for " + user.getUsername(), "SUCCESS");
    }

    private String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 2) return "***" + email.substring(Math.max(0, at));
        return email.substring(0, 2) + "***" + email.substring(at);
    }
}
