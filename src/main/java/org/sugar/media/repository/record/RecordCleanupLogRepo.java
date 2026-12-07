package org.sugar.media.repository.record;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.sugar.media.model.record.RecordCleanupLogModel;

import java.util.List;
import java.util.Optional;

/**
 * 录像清理日志仓库。
 */
@Repository
public interface RecordCleanupLogRepo
        extends JpaRepository<RecordCleanupLogModel, Long>, JpaSpecificationExecutor<RecordCleanupLogModel> {

    /** 取某租户最近一条清理日志（按开始时间倒序） */
    Optional<RecordCleanupLogModel> findFirstByTenantIdOrderByStartTimeDesc(Long tenantId);

    /** 统计某租户失败状态的清理任务数量 */
    long countByTenantIdAndStatus(Long tenantId, String status);

    /** 分页查询（保留，供后续按条件扩展；当前用 Specification） */
    Page<RecordCleanupLogModel> findByTenantIdOrderByStartTimeDesc(Long tenantId, Pageable pageable);

    /** 按租户统计累计释放空间 */
    @Query("select coalesce(sum(l.deletedSize), 0) from RecordCleanupLogModel l where l.tenantId = :tenantId")
    Long sumDeletedSize(@Param("tenantId") Long tenantId);

    /** 取租户最近 N 条日志，用于统计卡 */
    List<RecordCleanupLogModel> findTop5ByTenantIdOrderByStartTimeDesc(Long tenantId);
}
