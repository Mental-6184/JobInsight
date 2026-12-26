package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobinsight.dto.PasswordUpdateRequest;
import com.jobinsight.dto.PreferenceUpdateRequest;
import com.jobinsight.dto.ProfileUpdateRequest;
import com.jobinsight.entity.SysRole;
import com.jobinsight.entity.SysUser;
import com.jobinsight.entity.UserPreference;
import com.jobinsight.entity.UserProfile;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.SysRoleMapper;
import com.jobinsight.mapper.SysUserMapper;
import com.jobinsight.mapper.UserPreferenceMapper;
import com.jobinsight.mapper.UserProfileMapper;
import com.jobinsight.vo.UserProfileVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;

@Service
@RequiredArgsConstructor
public class UserService {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final UserProfileMapper profileMapper;
    private final UserPreferenceMapper preferenceMapper;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper;
    private final SensitiveWordService sensitiveWordService;

    public UserProfileVO getProfile(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }
        List<String> roles = roleMapper.selectRolesByUserId(userId)
                .stream().map(SysRole::getRoleCode).toList();
        UserProfile profile = getOrCreateProfile(userId);
        UserPreference pref = getOrCreatePreference(userId);

        List<String> skills = parseSkills(profile.getSkillsJson());
        return UserProfileVO.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .avatar(user.getAvatar())
                .email(user.getEmail())
                .phone(maskPhone(user.getPhone()))
                .roles(roles)
                .realName(profile.getRealName())
                .school(profile.getSchool())
                .major(profile.getMajor())
                .graduationYear(profile.getGraduationYear())
                .education(profile.getEducation())
                .skills(skills)
                .resumeFileName(profile.getResumeFileName())
                .hasResumeText(StringUtils.hasText(profile.getResumeText()))
                .targetCities(pref.getTargetCities())
                .targetCategories(pref.getTargetCategories())
                .expectedSalaryMin(pref.getExpectedSalaryMin())
                .expectedSalaryMax(pref.getExpectedSalaryMax())
                .recruitBatch(pref.getRecruitBatch())
                .build();
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateProfile(Long userId, ProfileUpdateRequest req) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }
        if (StringUtils.hasText(req.getNickname())) {
            sensitiveWordService.assertClean(req.getNickname(), "昵称");
            user.setNickname(req.getNickname().trim());
        }
        if (req.getAvatar() != null) {
            user.setAvatar(StringUtils.hasText(req.getAvatar()) ? req.getAvatar().trim() : null);
        }
        if (req.getEmail() != null) {
            user.setEmail(StringUtils.hasText(req.getEmail()) ? req.getEmail().trim() : null);
        }
        if (req.getPhone() != null && !req.getPhone().contains("****")) {
            user.setPhone(StringUtils.hasText(req.getPhone()) ? req.getPhone().trim() : null);
        }
        userMapper.updateById(user);

        UserProfile profile = getOrCreateProfile(userId);
        profile.setRealName(req.getRealName());
        profile.setSchool(req.getSchool());
        profile.setMajor(req.getMajor());
        profile.setGraduationYear(req.getGraduationYear());
        profile.setEducation(req.getEducation());
        if (req.getSkills() != null) {
            try {
                profile.setSkillsJson(objectMapper.writeValueAsString(req.getSkills()));
            } catch (Exception e) {
                throw new BusinessException("技能列表序列化失败");
            }
        }
        profileMapper.updateById(profile);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updatePreference(Long userId, PreferenceUpdateRequest req) {
        if (req.getExpectedSalaryMin() != null && req.getExpectedSalaryMax() != null
                && req.getExpectedSalaryMin() > req.getExpectedSalaryMax()) {
            throw new BusinessException("期望最低薪资不能高于最高薪资");
        }
        UserPreference pref = getOrCreatePreference(userId);
        pref.setTargetCities(req.getTargetCities());
        pref.setTargetCategories(req.getTargetCategories());
        pref.setExpectedSalaryMin(req.getExpectedSalaryMin());
        pref.setExpectedSalaryMax(req.getExpectedSalaryMax());
        pref.setRecruitBatch(req.getRecruitBatch());
        preferenceMapper.updateById(pref);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updatePassword(Long userId, PasswordUpdateRequest req) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }
        if (!passwordEncoder.matches(req.getOldPassword(), user.getPasswordHash())) {
            throw new BusinessException("原密码不正确");
        }
        user.setPasswordHash(passwordEncoder.encode(req.getNewPassword()));
        userMapper.updateById(user);
    }

    public UserProfile getOrCreateProfile(Long userId) {
        UserProfile profile = profileMapper.selectOne(new LambdaQueryWrapper<UserProfile>()
                .eq(UserProfile::getUserId, userId));
        if (profile == null) {
            profile = new UserProfile();
            profile.setUserId(userId);
            profileMapper.insert(profile);
        }
        return profile;
    }

    public UserPreference getOrCreatePreference(Long userId) {
        UserPreference pref = preferenceMapper.selectOne(new LambdaQueryWrapper<UserPreference>()
                .eq(UserPreference::getUserId, userId));
        if (pref == null) {
            pref = new UserPreference();
            pref.setUserId(userId);
            preferenceMapper.insert(pref);
        }
        return pref;
    }

    public List<String> parseSkills(String skillsJson) {
        if (!StringUtils.hasText(skillsJson)) {
            return Collections.emptyList();
        }
        try {
            return objectMapper.readValue(skillsJson, new TypeReference<>() {});
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private String maskPhone(String phone) {
        if (!StringUtils.hasText(phone) || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
