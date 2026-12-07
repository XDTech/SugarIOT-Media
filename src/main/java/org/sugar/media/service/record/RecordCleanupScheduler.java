package org.sugar.media.service.record;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.sugar.media.enums.CleanupTypeEnum;
import org.sugar.media.model.record.RecordPolicyModel;
import org.sugar.media.repository.record.RecordPolicyRepo;

import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 录像自动清理定时任务。
 *
 * <p>每 60 秒扫描一次所有「已开启自动覆盖」的租户策略，按每个租户自己配置的
 * cleanupInterval（分钟）判断距离上次清理是否已到期；到期则调用 {@link RecordCleanupService}
 * 执行清理。真正的并发控制由清理服务内部的 Redis 分布式锁保证，多实例部署不会重复清理。</p>
 */
@Component
@Slf4j
public class RecordCleanupScheduler {

    /** 扫描周期：60 秒 */
    private static final long SCAN_INTERVAL_MS = 60_000L;

    @Resource
    private RecordPolicyRepo recordPolicyRepo;

    @Resource
    private RecordCleanupService recordCleanupService;

    @Scheduled(fixedDelay = SCAN_INTERVAL_MS)
    public void scanAndCleanup() {
        List<RecordPolicyModel> policies;
        try {
            policies = recordPolicyRepo.findAll();
        } catch (Exception e) {
            log.error("[录像清理] 扫描策略失败", e);
            return;
        }

        long now = System.currentTimeMillis();
        for (RecordPolicyModel policy : policies) {
            try {
                if (policy.getTenantId() == null || !Boolean.TRUE.equals(policy.getEnabled())) {
                    continue;
                }
                int intervalMinutes = policy.getCleanupInterval() == null
                        ? 60 : Math.max(1, policy.getCleanupInterval());
                long intervalMs = TimeUnit.MINUTES.toMillis(intervalMinutes);
                Date last = policy.getLastCleanupTime();

                // 从未清理过：立即执行一次；否则按下次到期时间判断
                boolean due = last == null || (now - last.getTime()) >= intervalMs;
                if (!due) {
                    continue;
                }

                log.info("[录像清理] 租户 {} 清理到期（间隔{}分钟），触发自动清理",
                        policy.getTenantId(), intervalMinutes);
                recordCleanupService.cleanup(policy.getTenantId(), CleanupTypeEnum.AUTO);
            } catch (Exception e) {
                log.error("[录像清理] 租户 {} 自动清理异常", policy.getTenantId(), e);
            }
        }
    }
}
