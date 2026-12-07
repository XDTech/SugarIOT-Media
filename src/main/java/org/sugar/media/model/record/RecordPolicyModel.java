package org.sugar.media.model.record;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.UpdateTimestamp;

import java.util.Date;

/**
 * 录像存储策略：每个租户一条，控制该租户录像的自动覆盖（过期清理）行为。
 *
 * <p>平台全局默认策略属于管理员端能力，当前项目只有租户端，故不引入 global 记录；
 * 每个租户首次进入配置页时由 RecordPolicyService 自动创建一条默认策略。</p>
 */
@Data
@Entity
@Table(name = "m_record_policy", schema = "public")
@DynamicInsert
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class RecordPolicyModel {

    @Id
    @GeneratedValue(generator = "snowFlakeId")
    @GenericGenerator(name = "snowFlakeId", strategy = "org.sugar.media.utils.SnowflakeId")
    @Column(name = "id")
    private Long id;

    /** 租户 ID；同一租户仅一条策略 */
    @NotNull
    @Column(unique = true)
    private Long tenantId;

    /** 是否开启自动覆盖（过期自动清理） */
    private Boolean enabled;

    /** 录像保留天数，最小 1 天 */
    private Integer retentionDays;

    /** 清理执行间隔，单位分钟 */
    private Integer cleanupInterval;

    /** 上次清理时间（由清理任务自动更新） */
    private Date lastCleanupTime;

    /** 备注 */
    private String remark;

    @CreationTimestamp
    private Date createdAt;

    @UpdateTimestamp
    private Date updatedAt;
}
