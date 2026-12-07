package org.sugar.media.service.record;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.sugar.media.model.record.RecordCleanupLogModel;
import org.sugar.media.model.record.RecordModel;
import org.sugar.media.model.record.RecordPolicyModel;
import org.sugar.media.repository.record.RecordCleanupLogRepo;
import org.sugar.media.repository.record.RecordPolicyRepo;
import org.sugar.media.repository.record.RecordRepo;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 录像存储统计服务：汇总当前租户的录像概况、策略状态与最近清理结果。
 */
@Service
@Slf4j
public class RecordStorageService {

    @Resource
    private RecordRepo recordRepo;

    @Resource
    private RecordPolicyRepo recordPolicyRepo;

    @Resource
    private RecordCleanupLogRepo recordCleanupLogRepo;

    @Resource
    private RecordCleanupService recordCleanupService;

    /** 存储统计 */
    public Map<String, Object> getStat(Long tenantId) {
        RecordPolicyModel policy = recordCleanupService.getOrCreatePolicy(tenantId);
        int retentionDays = policy.getRetentionDays() == null ? 30 : Math.max(1, policy.getRetentionDays());

        // 录像总数（当前租户）
        Specification<RecordModel> tenantSpec = (root, query, cb) ->
                cb.equal(root.get("tenantId"), tenantId);
        long totalCount = recordRepo.count(tenantSpec);

        // 总容量：遍历求和（m_record 单租户数据量可控；fileSize 为空则跳过）
        long totalSize = 0L;
        for (RecordModel r : recordRepo.findAll(tenantSpec)) {
            if (r.getFileSize() != null) {
                totalSize += r.getFileSize();
            }
        }

        // 已过期录像数量
        long expiredCount = recordCleanupService.countExpired(tenantId, retentionDays);

        // 最近一次清理日志
        Optional<RecordCleanupLogModel> lastLogOpt =
                recordCleanupLogRepo.findFirstByTenantIdOrderByStartTimeDesc(tenantId);
        RecordCleanupLogModel lastLog = lastLogOpt.orElse(null);

        // 累计失败次数
        long failedCount = recordCleanupLogRepo.countByTenantIdAndStatus(tenantId, "FAILED")
                + recordCleanupLogRepo.countByTenantIdAndStatus(tenantId, "PARTIAL");

        // 下次清理时间 = 上次清理时间 + 间隔；从未清理则为空
        Date lastCleanupTime = policy.getLastCleanupTime();
        Date nextCleanupTime = null;
        if (lastCleanupTime != null) {
            int interval = policy.getCleanupInterval() == null ? 60 : Math.max(1, policy.getCleanupInterval());
            nextCleanupTime = new Date(lastCleanupTime.getTime() + interval * 60_000L);
        }

        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("totalCount", totalCount);
        stat.put("totalSize", totalSize);
        stat.put("retentionDays", retentionDays);
        stat.put("expiredCount", expiredCount);
        stat.put("enabled", Boolean.TRUE.equals(policy.getEnabled()));
        stat.put("cleanupInterval", policy.getCleanupInterval() == null ? 60 : policy.getCleanupInterval());
        stat.put("lastCleanupTime", lastCleanupTime);
        stat.put("nextCleanupTime", nextCleanupTime);
        stat.put("lastReleasedSize", lastLog == null ? 0L : (lastLog.getDeletedSize() == null ? 0L : lastLog.getDeletedSize()));
        stat.put("lastCleanupStatus", lastLog == null ? null : lastLog.getStatus());
        stat.put("failedCount", failedCount);
        return stat;
    }

    /** 更新租户策略：保留天数最小 1，清理间隔最小 1 分钟 */
    public RecordPolicyModel updatePolicy(Long tenantId, Boolean enabled, Integer retentionDays,
                                          Integer cleanupInterval, String remark) {
        RecordPolicyModel policy = recordCleanupService.getOrCreatePolicy(tenantId);
        if (enabled != null) {
            policy.setEnabled(enabled);
        }
        if (retentionDays != null) {
            policy.setRetentionDays(Math.max(1, retentionDays));
        }
        if (cleanupInterval != null) {
            policy.setCleanupInterval(Math.max(1, cleanupInterval));
        }
        if (remark != null) {
            policy.setRemark(remark);
        }
        return recordPolicyRepo.save(policy);
    }
}
