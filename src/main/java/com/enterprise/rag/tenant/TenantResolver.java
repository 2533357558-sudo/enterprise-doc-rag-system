package com.enterprise.rag.tenant;

import java.util.regex.Pattern;

/**
 * 访客租户解析:每个浏览器一个访客 ID(前端 localStorage 生成),
 * 文档库、检索、问答全部按访客隔离——访客之间互不可见,AI 只基于本人上传的文档回答。
 * 头:X-Visitor-Id;SSE 无法自定义头,支持 vid 查询参数兜底。
 */
public final class TenantResolver {

    public static final String HEADER = "X-Visitor-Id";
    public static final String PARAM = "vid";
    private static final Pattern VALID = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    private TenantResolver() {
    }

    public static String resolve(String headerValue, String paramValue) {
        String candidate = (headerValue != null && !headerValue.isBlank()) ? headerValue : paramValue;
        if (candidate == null || !VALID.matcher(candidate).matches()) {
            throw new IllegalArgumentException("缺少有效的访客标识(X-Visitor-Id 头或 vid 参数)");
        }
        return candidate;
    }
}
