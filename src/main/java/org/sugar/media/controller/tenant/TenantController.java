package org.sugar.media.controller.tenant;

import cn.dev33.satoken.annotation.SaCheckRole;
import jakarta.annotation.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.sugar.media.beans.ResponseBean;
import org.sugar.media.model.TenantModel;
import org.sugar.media.service.tenant.TenantService;

import java.util.Map;

/**
 * 租户管理接口。
 *
 * <p>创建租户由平台管理员（root）操作，租户编码由
 * {@link TenantService#generateTenantCode()} 自动生成，调用方无需传入。</p>
 */
@RestController
@RequestMapping("/tenant")
public class TenantController {

    @Resource
    private TenantService tenantService;

    /**
     * 生成租户：自动分配 6 位租户编码并落库。
     *
     * <p>请求体：
     * <pre>
     * {
     *   "name": "租户名称",
     *   "creditCode": "统一社会信用代码（可选）"
     * }
     * </pre>
     * 返回保存后的租户，其中 {@code code} 为自动生成的租户编码。</p>
     */
    @PostMapping("/create")
    public ResponseEntity<?> createTenant(@RequestBody Map<String, Object> body) {
        Object nameObj = body == null ? null : body.get("name");
        if (nameObj == null || String.valueOf(nameObj).trim().isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("租户名称不能为空"));
        }
        String name = String.valueOf(nameObj).trim();
        String creditCode = body.get("creditCode") == null ? null : String.valueOf(body.get("creditCode")).trim();

        try {
            TenantModel tenant = tenantService.createTenant(name, creditCode);
            return ResponseEntity.ok(ResponseBean.success(tenant));
        } catch (IllegalArgumentException e) {
            // 租户名称/账号重复等业务校验失败
            return ResponseEntity.ok(ResponseBean.fail(e.getMessage()));
        }
    }
}
