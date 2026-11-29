package com.enterprise.rag.web;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.enterprise.rag.tenant.SpaceService;
import com.enterprise.rag.tenant.TenantResolver;

/**
 * 共享空间 API:
 * - POST /api/space/join  {code}  绑定空间码(共享文档库合并)
 * - POST /api/space/leave         解绑,恢复自己的私库(自己上传的文档始终保留)
 * - GET  /api/space/info          我的空间码 / 已加入的空间 / 空间人数
 */
@RestController
@RequestMapping("/api/space")
public class SpaceController {

    private final SpaceService spaceService;

    public SpaceController(SpaceService spaceService) {
        this.spaceService = spaceService;
    }

    @PostMapping("/join")
    public Map<String, Object> join(
            @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
            @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam,
            @RequestBody Map<String, String> body) throws Exception {
        String tenantId = requireTenant(vid, vidParam);
        String code = body == null ? null : body.get("code");
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("缺少空间码 code");
        }
        spaceService.join(code.trim(), tenantId);
        return spaceService.info(tenantId);
    }

    @PostMapping("/leave")
    public Map<String, Object> leave(
            @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
            @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam) throws Exception {
        String tenantId = requireTenant(vid, vidParam);
        spaceService.leave(tenantId);
        return spaceService.info(tenantId);
    }

    @GetMapping("/info")
    public Map<String, Object> info(
            @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
            @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam) throws Exception {
        return spaceService.info(requireTenant(vid, vidParam));
    }

    private String requireTenant(String vid, String vidParam) {
        String tenantId = TenantResolver.resolve(vid, vidParam);
        if (tenantId == null) {
            throw new IllegalArgumentException("缺少访客标识(X-Visitor-Id)");
        }
        return tenantId;
    }
}
