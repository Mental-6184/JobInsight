package com.jobinsight.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.*;
import com.jobinsight.mapper.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 开发/演示环境默认账号幂等初始化（逐个检查创建，确保新增推广员等角色账号自动就绪）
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

    @Override
    public void run(String... args) {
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
