package org.sugar.media.controller.record;

import jakarta.annotation.Resource;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.sugar.media.beans.ResponseBean;
import org.sugar.media.enums.CleanupTypeEnum;
import org.sugar.media.model.record.RecordCleanupLogModel;
import org.sugar.media.model.record.RecordPolicyModel;
import org.sugar.media.security.UserSecurity;
import org.sugar.media.service.record.RecordCleanupLogService;
import org.sugar.media.service.record.RecordCleanupService;
import org.sugar.media.service.record.RecordStorageService;

import java.util.Map;

/**
 * 录像存储配置接口（租户端）。
 *
 * <p>提供策略读取/更新、存储统计、清理日志分页，以及租户级手动清理。
 * 平台全局默认策略、全平台清理等管理员端能力暂不实现。</p>
 */
@RestController
@RequestMapping("/record/storage")
public class RecordStorageController {

    @Resource
    private RecordStorageService recordStorageService;

    @Resource
    private RecordCleanupService recordCleanupService;

    @Resource
    private RecordCleanupLogService recordCleanupLogService;

    @Resource
    private UserSecurity userSecurity;

    /** 读取当前租户的录像存储策略（不存在则创建默认） */
    @GetMapping("/policy")
    public ResponseEntity<?> getPolicy() {
        Long tenantId = userSecurity.getCurrentTenantId();
        RecordPolicyModel policy = recordCleanupService.getOrCreatePolicy(tenantId);
        return ResponseEntity.ok(ResponseBean.success(policy));
    }

    /** 更新当前租户的录像存储策略 */
    @PutMapping("/policy")
    public ResponseEntity<?> updatePolicy(@RequestBody Map<String, Object> body) {
        Long tenantId = userSecurity.getCurrentTenantId();
        Boolean enabled = toBool(body.get("enabled"));
        Integer retentionDays = toInt(body.get("retentionDays"));
        Integer cleanupInterval = toInt(body.get("cleanupInterval"));
        String remark = body.get("remark") == null ? null : String.valueOf(body.get("remark"));
        RecordPolicyModel policy = recordStorageService.updatePolicy(
                tenantId, enabled, retentionDays, cleanupInterval, remark);
        return ResponseEntity.ok(ResponseBean.success(policy));
    }

    /** 录像存储统计 */
    @GetMapping("/stat")
    public ResponseEntity<?> stat() {
        Long tenantId = userSecurity.getCurrentTenantId();
        return ResponseEntity.ok(ResponseBean.success(recordStorageService.getStat(tenantId)));
    }

    /** 清理日志分页（按当前租户隔离） */
    @GetMapping("/cleanup/log/page/list")
    public ResponseEntity<?> cleanupLogPageList(
            @RequestParam Integer pi,
            @RequestParam Integer ps,
            @RequestParam(required = false) String cleanupType,
            @RequestParam(required = false) String status) {
        Long tenantId = userSecurity.getCurrentTenantId();
        Page<RecordCleanupLogModel> page =
                recordCleanupLogService.pageList(pi, ps, tenantId, cleanupType, status);
        return ResponseEntity.ok(ResponseBean.success(page.getTotalElements(), page.getContent()));
    }

    /**
     * 手动执行清理（租户管理员可清理本租户录像，规则与自动清理完全一致）。
     * 若已有任务在执行则返回提示。
     */
    @PostMapping("/cleanup/manual")
    public ResponseEntity<?> manualCleanup() {
        Long tenantId = userSecurity.getCurrentTenantId();
        RecordCleanupLogModel result = recordCleanupService.cleanup(tenantId, CleanupTypeEnum.MANUAL);
        if (result == null) {
            return ResponseEntity.ok(ResponseBean.fail("已有清理任务正在执行，请稍后再试"));
        }
        return ResponseEntity.ok(ResponseBean.success(result));
    }

    private Integer toInt(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Boolean toBool(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        return Boolean.parseBoolean(String.valueOf(value));
    }
}
