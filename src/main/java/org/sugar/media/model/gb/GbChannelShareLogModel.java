package org.sugar.media.model.gb;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.GenericGenerator;
import org.sugar.media.enums.GbChannelSourceTypeEnum;

import java.util.Date;

/**
 * 通道共享操作日志。
 *
 * 记录共享/取消共享/启停/重推目录/目录推送结果等操作，严格按租户隔离。
 */
@Data
@Entity
@Table(name = "gb_channel_share_log", schema = "public", indexes = {
        @Index(name = "idx_gcsl_tenant", columnList = "tenantId"),
        @Index(name = "idx_gcsl_platform", columnList = "platformId")
})
@DynamicInsert
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class GbChannelShareLogModel {

    @Id
    @GeneratedValue(generator = "snowFlakeId")
    @GenericGenerator(name = "snowFlakeId", strategy = "org.sugar.media.utils.SnowflakeId")
    private Long id;

    @CreationTimestamp
    private Date createdAt;

    /** 操作时间（业务时间） */
    private Date operateTime;

    private Long tenantId;
    private Long operatorId;
    private String operatorName;

    private Long platformId;
    private String platformName;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "varchar(16)")
    private GbChannelSourceTypeEnum sourceType;

    private Long sourceId;
    private String channelName;

    /** 操作类型：SHARE / BATCH_SHARE / UPDATE / ENABLE / DISABLE / CANCEL / BATCH_CANCEL / REPUSH / PUSH_SUCCESS / PUSH_FAIL */
    private String operation;

    /** 执行结果：SUCCESS / FAIL */
    private String result;

    /** 失败原因 */
    @Column(columnDefinition = "text")
    private String failReason;
}
