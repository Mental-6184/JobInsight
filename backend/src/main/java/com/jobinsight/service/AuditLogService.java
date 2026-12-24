package com.jobinsight.service;

import com.jobinsight.entity.AuditLog;
import com.jobinsight.mapper.AuditLogMapper;
import com.jobinsight.security.LoginUser;
import com.jobinsight.security.RateLimitAspect;
import com.jobinsight.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Service
@RequiredArgsConstructor
public class AuditLogService {

    private final AuditLogMapper auditLogMapper;

    public void record(String module, String action, String targetType, String targetId, String detail, String result) {
        AuditLog log = new AuditLog();
        LoginUser user = SecurityUtils.getCurrentUserOrNull();
        if (user != null) {
            log.setOperatorId(user.getUserId());
            log.setOperatorName(user.getUsername());
        }
        log.setModule(module);
        log.setAction(action);
        log.setTargetType(targetType);
        log.setTargetId(targetId);
        log.setDetail(detail != null && detail.length() > 500 ? detail.substring(0, 500) : detail);
        log.setResult(result);
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            HttpServletRequest req = attrs.getRequest();
            log.setIpAddress(RateLimitAspect.getClientIp(req));
        }
        auditLogMapper.insert(log);
    }
}
