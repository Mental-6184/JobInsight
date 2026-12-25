package com.jobinsight.security;

/**
 * CSV 公式注入防护工具：防止导出的单元格以 =、+、-、@、\t、\r 开头在 Excel 中被作为公式执行
 */
public final class CsvSecurityUtil {

    private CsvSecurityUtil() {}

    public static String neutralizeFormula(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        char first = raw.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + raw;
        }
        return raw;
    }
}
