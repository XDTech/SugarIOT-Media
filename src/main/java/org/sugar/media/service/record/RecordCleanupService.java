package org.sugar.media.service.record;

import cn.hutool.core.convert.Convert;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.sugar.media.enums.CleanupStatusEnum;
import org.sugar.media.enums.CleanupTypeEnum;
import org.sugar.media.model.record.RecordCleanupLogModel;
import org.sugar.media.model.record.RecordModel;
import org.sugar.media.model.record.RecordPolicyModel;
import org.sugar.media.repository.record.RecordCleanupLogRepo;
import org.sugar.media.repository.record.RecordPolicyRepo;
import org.sugar.media.repository.record.RecordRepo;
import org.sugar.media.service.record.VideoRecordStorageService.DeleteResult;

import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 录像自动清理核心服务。自动定时与（后续）手动清理共用本服务的 {@link #cleanup} 方法，
 * 保证清理规则完全一致。
 *
 * <p>关键流程（需求「五、自动清理业务流程」）：</p>
 * <ol>
 *   <li>读取租户策略，取保留天数；</li>
 *   <li>计算截止时间 cutoff = 当前时间 - 保留天数；</li>
 *   <li>按「录像结束时间 startTime + timeLen &lt; cutoff」筛选过期录像；</li>
 *   <li>分批（每批 100 条）处理，先删 ZLM 物理文件，成功后再删 m_record 记录；</li>
 *   <li>物理删除失败则保留数据库记录，下一轮重试；</li>
 *   <li>全程记录清理日志，并更新策略的 lastCleanupTime。</li>
 * </ol>
 */
@Service
@Slf4j
public class RecordCleanupService {

    /** 每批清理条数 */
    public static final int BATCH_SIZE = 100;
    /** 单租户锁过期时间（分钟），大于单次清理最长可能耗时 */
    private static final int LOCK_EXPIRE_MINUTES = 30;
    /** 锁 key 前缀，按租户隔离，避免多租户互相阻塞 */
    private static final String LOCK_KEY_PREFIX = "record:cleanup:lock:";

    @Resource
    private RecordRepo recordRepo;

    @Resource
    private RecordPolicyRepo recordPolicyRepo;

    @Resource
    private RecordCleanupLogRepo recordCleanupLogRepo;

    @Resource
    private VideoRecordStorageService videoRecordStorageService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 对指定租户执行一次清理。返回结果日志；若该租户有任务正在执行则返回 null。
     *
     * @param tenantId 租户 ID
     * @param type     清理类型（AUTO / MANUAL）
     */
    public RecordCleanupLogModel cleanup(Long tenantId, CleanupTypeEnum type) {
        if (tenantId == null) {
            log.warn("[录像清理] 租户ID为空，跳过清理");
            return null;
        }

        String lockKey = LOCK_KEY_PREFIX + tenantId;
        String lockValue = UUID.randomUUID().toString();
        boolean locked = acquireLock(lockKey, lockValue);
        if (!locked) {
            log.info("[录像清理] 租户 {} 已有清理任务执行中，跳过本次", tenantId);
            return null;
        }

        try {
            return doCleanup(tenantId, type);
        } finally {
            releaseLock(lockKey, lockValue);
        }
    }

    /** 获取 Redis 锁；Redis 异常时降级为不加锁（保证单机可用） */
    private boolean acquireLock(String lockKey, String lockValue) {
        try {
            Boolean ok = stringRedisTemplate.opsForValue()
                    .setIfAbsent(lockKey, lockValue, Duration.ofMinutes(LOCK_EXPIRE_MINUTES));
            return Boolean.TRUE.equals(ok);
        } catch (Exception e) {
            log.warn("[录像清理] 获取Redis分布式锁失败，降级为不加锁执行: {}", e.getMessage());
            return true;
        }
    }

    /** 安全释放锁：仅当 value 匹配时删除，避免误删他人锁 */
    private void releaseLock(String lockKey, String lockValue) {
        try {
            String current = stringRedisTemplate.opsForValue().get(lockKey);
            if (lockValue.equals(current)) {
                stringRedisTemplate.delete(lockKey);
            }
        } catch (Exception e) {
            log.warn("[录像清理] 释放Redis锁失败: {}", e.getMessage());
        }
    }

    private RecordCleanupLogModel doCleanup(Long tenantId, CleanupTypeEnum type) {
        // 1. 读取策略与保留天数（最小 1 天，缺省 30 天）
        RecordPolicyModel policy = recordPolicyRepo.findByTenantId(tenantId).orElse(null);
        int retentionDays = policy != null && policy.getRetentionDays() != null
                ? Math.max(1, policy.getRetentionDays()) : 30;

        // 2. 计算截止时间（滚动时间：当前 - N 天），录像结束时间必须早于它
        long cutoffSeconds = System.currentTimeMillis() / 1000L - retentionDays * 86400L;
        Date cutoffTime = new Date(cutoffSeconds * 1000L);

        log.info("[录像清理] 开始: tenantId={}, type={}, retentionDays={}, cutoff={}",
                tenantId, type, retentionDays, cutoffTime);

        // 3. 创建执行日志（RUNNING）
        RecordCleanupLogModel cleanupLog = new RecordCleanupLogModel();
        cleanupLog.setTenantId(tenantId);
        cleanupLog.setCleanupType(type.name());
        cleanupLog.setRetentionDays(retentionDays);
        cleanupLog.setCutoffTime(cutoffTime);
        cleanupLog.setStartTime(new Date());
        cleanupLog.setStatus(CleanupStatusEnum.RUNNING.name());
        cleanupLog.setTotalCount(0);
        cleanupLog.setSuccessCount(0);
        cleanupLog.setFailedCount(0);
        cleanupLog.setDeletedSize(0L);
        cleanupLog = recordCleanupLogRepo.save(cleanupLog);

        int total = 0;
        int success = 0;
        int failed = 0;
        int skippedInUse = 0;
        long deletedSize = 0L;
        List<String> errors = new ArrayList<>();

        // 4. 游标分批：用 id > lastId 推进，避免「边删边翻页」导致记录被跳过。
        //    每批查 100 条，只取 id 升序，前一批删除/跳过不影响后续游标。
        long lastId = 0L;
        while (true) {
            List<RecordModel> batch = findExpiredBatch(tenantId, cutoffSeconds, lastId, BATCH_SIZE);
            if (batch.isEmpty()) {
                break;
            }
            for (RecordModel record : batch) {
                lastId = record.getId();
                total++;

                try {
                    DeleteResult result = videoRecordStorageService.delete(record);
                    if (result == DeleteResult.DELETED) {
                        // 物理文件已删除/不存在，此时才删除数据库记录
                        long size = Convert.toLong(record.getFileSize(), 0L);
                        recordRepo.delete(record);
                        success++;
                        deletedSize += size;
                    } else if (result == DeleteResult.IN_USE) {
                        // 正在录制/观看，暂缓，下一轮重试
                        skippedInUse++;
                    } else {
                        failed++;
                        appendError(errors, "记录[" + record.getId() + "]物理文件删除失败，已保留数据库记录");
                    }
                } catch (Exception e) {
                    failed++;
                    log.error("[录像清理] 单条清理异常: recordId={}", record.getId(), e);
                    appendError(errors, "记录[" + record.getId() + "]异常: " + e.getMessage());
                }
            }
            // 不足一批说明已到末尾
            if (batch.size() < BATCH_SIZE) {
                break;
            }
        }

        // 5. 汇总日志状态
        CleanupStatusEnum status;
        if (failed == 0) {
            status = CleanupStatusEnum.SUCCESS;
        } else if (success > 0) {
            status = CleanupStatusEnum.PARTIAL;
        } else {
            status = CleanupStatusEnum.FAILED;
        }
        if (skippedInUse > 0) {
            errors.add("本轮跳过 " + skippedInUse + " 条正在录制/观看的录像，待下一轮处理");
        }

        cleanupLog.setTotalCount(total);
        cleanupLog.setSuccessCount(success);
        cleanupLog.setFailedCount(failed);
        cleanupLog.setDeletedSize(deletedSize);
        cleanupLog.setStatus(status.name());
        cleanupLog.setEndTime(new Date());
        cleanupLog.setErrorMessage(joinErrors(errors));
        recordCleanupLogRepo.save(cleanupLog);

        // 6. 更新策略上次清理时间
        if (policy != null) {
            policy.setLastCleanupTime(new Date());
            recordPolicyRepo.save(policy);
        }

        log.info("[录像清理] 结束: tenantId={}, total={}, success={}, failed={}, skippedInUse={}, released={} bytes, status={}",
                tenantId, total, success, failed, skippedInUse, deletedSize, status);
        return cleanupLog;
    }

    /**
     * 查询一批过期录像：录像结束时间(startTime + timeLen) &lt; cutoff 且 id &gt; lastId。
     * startTime 为秒级时间戳，timeLen 为秒；两者任一为空都不处理（视为未结束/数据不全）。
     */
    private List<RecordModel> findExpiredBatch(Long tenantId, long cutoffSeconds, long lastId, int limit) {
        Specification<RecordModel> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));
            predicates.add(cb.greaterThan(root.get("id"), lastId));
            predicates.add(cb.isNotNull(root.get("startTime")));
            predicates.add(cb.isNotNull(root.get("timeLen")));
            // 结束时间 = 开始时间(秒) + 时长(秒)
            Expression<Double> endTime = cb.sum(
                    root.get("startTime").as(Double.class),
                    root.get("timeLen").as(Double.class));
            predicates.add(cb.lessThan(endTime, (double) cutoffSeconds));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        PageRequest pageRequest = PageRequest.of(0, limit, Sort.by(Sort.Direction.ASC, "id"));
        return recordRepo.findAll(spec, pageRequest).getContent();
    }

    /** 统计租户当前的过期录像数量（不执行删除），供统计卡展示 */
    public long countExpired(Long tenantId, int retentionDays) {
        long cutoffSeconds = System.currentTimeMillis() / 1000L - retentionDays * 86400L;
        Specification<RecordModel> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));
            predicates.add(cb.isNotNull(root.get("startTime")));
            predicates.add(cb.isNotNull(root.get("timeLen")));
            Expression<Double> endTime = cb.sum(
                    root.get("startTime").as(Double.class),
                    root.get("timeLen").as(Double.class));
            predicates.add(cb.lessThan(endTime, (double) cutoffSeconds));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        return recordRepo.count(spec);
    }

    /** 取租户当前生效的策略，不存在则创建默认策略（关闭、30 天、60 分钟） */
    public RecordPolicyModel getOrCreatePolicy(Long tenantId) {
        Optional<RecordPolicyModel> existing = recordPolicyRepo.findByTenantId(tenantId);
        if (existing.isPresent()) {
            return existing.get();
        }
        RecordPolicyModel policy = new RecordPolicyModel();
        policy.setTenantId(tenantId);
        policy.setEnabled(false);
        policy.setRetentionDays(30);
        policy.setCleanupInterval(60);
        policy.setRemark("系统默认策略");
        try {
            return recordPolicyRepo.save(policy);
        } catch (Exception e) {
            // 并发首次访问时唯一约束冲突，回读即可
            log.info("[录像清理] 默认策略已由其他请求创建，回读: tenantId={}", tenantId);
            return recordPolicyRepo.findByTenantId(tenantId).orElse(policy);
        }
    }

    private void appendError(List<String> errors, String msg) {
        if (errors.size() < 20) {
            errors.add(msg);
        }
    }

    private String joinErrors(List<String> errors) {
        if (errors.isEmpty()) {
            return null;
        }
        String joined = String.join("；", errors);
        return joined.length() > 2000 ? joined.substring(0, 2000) : joined;
    }
}
