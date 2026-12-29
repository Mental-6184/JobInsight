package com.jobinsight.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.*;
import com.jobinsight.mapper.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Arrays;

/**
 * 账号幂等初始化：
 * - 非 prod 环境：自动初始化 4 个开发/演示账号；
 * - prod 环境：严禁生成弱口令演示账号，仅当配置了强密码 INIT_SUPER_ADMIN_PASSWORD 时初始化唯一超级管理员。
 */
@Slf4j
@Component
@Order(2)
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final UserProfileMapper profileMapper;
    private final UserPreferenceMapper preferenceMapper;
    private final PasswordEncoder passwordEncoder;
    private final Environment environment;

    @Value("${jobinsight.init.super-admin-password:}")
    private String initSuperAdminPassword;

    @Override
    public void run(String... args) {
        boolean isProd = Arrays.asList(environment.getActiveProfiles()).contains("prod");
        if (isProd) {
            if (StringUtils.hasText(initSuperAdminPassword) && initSuperAdminPassword.trim().length() >= 10) {
                ensureSeedUser("admin", initSuperAdminPassword.trim(), "超级管理员", "ROLE_SUPER_ADMIN");
            } else {
                SysUser existingAdmin = userMapper.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, "admin"));
                if (existingAdmin == null) {
                    log.warn("[SECURITY] Production mode detected without INIT_SUPER_ADMIN_PASSWORD (>=10 chars). Skipping default admin creation.");
                }
            }
            return;
        }
        ensureSeedUser("admin", "Admin@2026!", "系统管理员", "ROLE_ADMIN");
        ensureSeedUser("operator", "Operator@2026!", "校招运营专员", "ROLE_OPERATOR");
        ensureSeedUser("promoter", "Promoter@2026!", "校招推广专员", "ROLE_PROMOTER");
        ensureSeedUser("student", "Student@2026!", "应届生测试账号", "ROLE_USER");
    }

    private void ensureSeedUser(String username, String rawPassword, String nickname, String roleCode) {
        SysUser existing = userMapper.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username));
        if (existing != null) {
            return;
        }
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setNickname(nickname);
        user.setStatus(1);
        userMapper.insert(user);

        SysRole role = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleCode, roleCode));
        if (role != null) {
            SysUserRole ur = new SysUserRole();
            ur.setUserId(user.getId());
            ur.setRoleId(role.getId());
            userRoleMapper.insert(ur);
        }

        UserProfile profile = new UserProfile();
        profile.setUserId(user.getId());
        profile.setEducation("本科");
        profileMapper.insert(profile);

        UserPreference pref = new UserPreference();
        pref.setUserId(user.getId());
        preferenceMapper.insert(pref);

        log.info("Initialized default account: {} ({})", username, roleCode);
    }
}
