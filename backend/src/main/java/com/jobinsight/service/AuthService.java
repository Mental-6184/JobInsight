package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.dto.LoginRequest;
import com.jobinsight.dto.RegisterRequest;
import com.jobinsight.entity.*;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.*;
import com.jobinsight.security.JwtAuthenticationFilter;
import com.jobinsight.security.JwtUtil;
import com.jobinsight.vo.LoginVO;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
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
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, req.getUsername().trim()));
        if (user == null || !passwordEncoder.matches(req.getPassword(), user.getPasswordHash())) {
            throw new BusinessException(401, "用户名或密码错误");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BusinessException(403, "账号已被禁用，请联系管理员");
        }

        List<String> roles = roleMapper.selectRolesByUserId(user.getId())
                .stream().map(SysRole::getRoleCode).toList();
        List<String> permissions = menuMapper.selectMenusByUserId(user.getId())
                .stream().map(SysMenu::getPermissionCode).filter(StringUtils::hasText).toList();

        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), roles);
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
}
