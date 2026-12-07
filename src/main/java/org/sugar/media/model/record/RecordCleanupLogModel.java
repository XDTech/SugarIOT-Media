package org.sugar.media.model.record;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.GenericGenerator;

import java.util.Date;

/**
 * 录像清理执行日志：每次自动/手动清理任务产生一条，记录本次清理的截止时间、
 * 待清理/成功/失败数量、释放空间与执行状态，供租户端「最近清理记录」展示。
 */
@Data
@Entity
@Table(name = "m_record_cleanup_log", schema = "public")
@DynamicInsert
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class RecordCleanupLogModel {

    @Id
    @GeneratedValue(generator = "snowFlakeId")
    @GenericGenerator(name = "snowFlakeId", strategy = "org.sugar.media.utils.SnowflakeId")
    @Column(name = "id")
    private Long id;

    /** 租户 ID */
    private Long tenantId;

    /** 清理类型：AUTO / MANUAL */
    @Column(length = 30)
    private String cleanupType;

    /** 本次执行采用的保留天数 */
    private Integer retentionDays;

    /** 本次清理截止时间：now - retentionDays */
    private Date cutoffTime;

    /** 待清理数量 */
    private Integer totalCount;

    /** 成功数量 */
    private Integer successCount;

    /** 失败数量 */
    private Integer failedCount;

    /** 成功释放空间，单位字节 */
    private Long deletedSize;

    /** 执行状态：RUNNING / SUCCESS / PARTIAL / FAILED */
    @Column(length = 20)
    private String status;

    /** 开始时间 */
    private Date startTime;

    /** 结束时间 */
    private Date endTime;

    /**
     * 错误信息（失败明细/异常堆栈摘要）。
     * 使用 PostgreSQL 的 text 类型即可满足大文本存储；
     * 不要加 @Lob —— 在 PostgreSQL 下 @Lob 会映射成 OID 大对象，
     * 无事务上下文读取时抛「Unable to access lob stream / 大型对象无法在自动确认事务模式使用」。
     */
    @Column(columnDefinition = "text")
    private String errorMessage;

    @CreationTimestamp
    private Date createdAt;
}
