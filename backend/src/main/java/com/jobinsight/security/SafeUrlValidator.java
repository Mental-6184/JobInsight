package com.jobinsight.security;

import com.jobinsight.exception.BusinessException;
import org.springframework.util.StringUtils;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.util.Locale;

/**
 * 集中式 SSRF 防护校验器：
 * 1. 仅允许 http/https 协议，禁止 userinfo（user@host）与空主机名；
 * 2. 使用 InetAddress.getAllByName 校验全部 DNS 解析结果（防多记录 DNS 绕过）；
 * 3. 阻断回环、私有网段、链路本地/云元数据(169.254.0.0/16)、CGNAT(100.64.0.0/10)、IPv6 ULA(fc00::/7)。
 */
public final class SafeUrlValidator {

    private SafeUrlValidator() {}

    public static URI validateExternalHttpUrl(String rawUrl) {
        if (!StringUtils.hasText(rawUrl)) {
            throw new BusinessException("URL 不能为空");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.contains("\r") || trimmed.contains("\n") || trimmed.contains("\0")) {
            throw new BusinessException("URL 包含非法控制字符");
        }
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (Exception ex) {
            throw new BusinessException("链接格式无效: " + ex.getMessage());
        }

        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new BusinessException("安全策略仅允许 http 或 https 协议链接");
        }
        if (uri.getRawUserInfo() != null) {
            throw new BusinessException("安全策略禁止 URL 中包含账号凭证信息");
        }
        String host = uri.getHost();
        if (!StringUtils.hasText(host)) {
            throw new BusinessException("链接格式无效，缺少主机名");
        }
        String lowerHost = host.toLowerCase(Locale.ROOT);
        if ("localhost".equals(lowerHost)
                || lowerHost.endsWith(".localhost")
                || lowerHost.endsWith(".local")
                || lowerHost.endsWith(".internal")
                || "metadata.google.internal".equals(lowerHost)) {
            throw new BusinessException("安全策略禁止访问本地或内网域名");
        }

        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses == null || addresses.length == 0) {
                throw new BusinessException("无法解析目标主机名");
            }
            for (InetAddress addr : addresses) {
                if (isBlockedAddress(addr)) {
                    throw new BusinessException("安全策略禁止访问内网、回环或云元数据地址");
                }
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("域名解析校验失败: " + e.getMessage());
        }
        return uri;
    }

    public static boolean isBlockedAddress(InetAddress addr) {
        if (addr.isAnyLocalAddress()
                || addr.isLoopbackAddress()
                || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress()
                || addr.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = addr.getAddress();
        if (addr instanceof Inet4Address && bytes.length == 4) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            // 0.0.0.0/8 (This network)
            if (b0 == 0) return true;
            // 100.64.0.0/10 (Carrier-Grade NAT / RFC 6598)
            if (b0 == 100 && b1 >= 64 && b1 <= 127) return true;
            // 169.254.0.0/16 (Link-local / Cloud metadata)
            if (b0 == 169 && b1 == 254) return true;
            // 198.18.0.0/15 (Benchmarking)
            if (b0 == 198 && (b1 == 18 || b1 == 19)) return true;
        }
        if (addr instanceof Inet6Address && bytes.length == 16) {
            int b0 = bytes[0] & 0xFF;
            // fc00::/7 (Unique Local Address)
            if ((b0 & 0xFE) == 0xFC) return true;
        }
        return false;
    }

    /**
     * 仅做静态协议/字面量校验（供单元测试无需外网 DNS 时直接验证）
     */
    public static boolean isBlockedIpLiteral(String ipLiteral) {
        try {
            InetAddress addr = InetAddress.getByName(ipLiteral);
            return isBlockedAddress(addr);
        } catch (Exception e) {
            return true;
        }
    }
}
