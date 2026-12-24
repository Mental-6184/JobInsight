package com.jobinsight.security;

import com.jobinsight.exception.BusinessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Collections;
import java.util.List;

public final class SecurityUtils {

    private SecurityUtils() {}

    public static LoginUser getCurrentUserOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser loginUser) {
            return loginUser;
        }
        return null;
    }

    public static LoginUser getCurrentUser() {
        LoginUser user = getCurrentUserOrNull();
        if (user == null) {
            throw new BusinessException(401, "请先登录");
        }
        return user;
    }

    public static Long getCurrentUserId() {
        return getCurrentUser().getUserId();
    }

    public static List<String> getCurrentRoles() {
        LoginUser user = getCurrentUserOrNull();
        return user == null ? Collections.emptyList() : user.getRoles();
    }
}
