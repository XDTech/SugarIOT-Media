package org.sugar.media.model.gb;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.UpdateTimestamp;
import org.sugar.media.enums.AppEnum;
import org.sugar.media.enums.GbChannelSourceTypeEnum;
import org.sugar.media.enums.GbPushStatusEnum;

import java.util.Date;

/**
 * Date:2024/12/13 11:55:25
 * Author：Tobin
 * Description: 级联共享通道（共享关系，不复制来源业务数据）
 */
@Data
@Entity
@Table(name = "gb_platform_channel", schema = "public", indexes = {
        @Index(name = "idx_device_tenantId", columnList = "tenantId"),
        @Index(name = "idx_device_Id", columnList = "deviceId"),
        @Index(name = "idx_gpc_platform", columnList = "platformId"),
        @Index(name = "idx_gpc_source", columnList = "sourceType,sourceId")
})
@DynamicInsert
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class GbPlatformChannelModel {
    @Id
    @GeneratedValue(generator = "snowFlakeId")
    @GenericGenerator(name = "snowFlakeId", strategy = "org.sugar.media.utils.SnowflakeId")
    @Column(name = "id")
    private Long id;

    /** 上级平台数据库主键（不是国标编号） */
    @NotNull
    private Long platformId;

    @NotNull
    private Long tenantId;

    @CreationTimestamp
    private Date createdAt;

    @UpdateTimestamp
    private Date updatedAt;

    // ==================== 来源关联（核心身份） ====================

    /** 来源类型：GB / PROXY / LIVE */
    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "varchar(16)")
    private GbChannelSourceTypeEnum sourceType;

    /** 来源业务表记录 ID；与 sourceType 组合唯一定位本地通道 */
    private Long sourceId;

    // ==================== 兼容旧字段 ====================
    // 旧版共享关系用 mediaId + app 定位通道；新逻辑以 sourceType+sourceId 为准。
    // 保留字段只是为了兼容历史数据与旧前端，不再参与唯一定位。

    /** @deprecated 使用 sourceType + sourceId */
    @Deprecated
    private Long mediaId;

    /** @deprecated 使用 sourceType */
    @Deprecated
    private AppEnum app;

    /** @deprecated 来源设备的国标编号，仅供旧索引兼容 */
    @Deprecated
    private String deviceId;

    // ==================== 目录信息（上级平台看到的） ====================

    /** 共享给上级平台使用的国标通道编号 */
    @NotBlank
    private String channelCode;

    /** 共享给上级平台使用的通道名称 */
    private String channelName;
    private String manufacturer;
    private String model;
    private String owner;
    private String civilCode;
    private String address;
    private Integer parental;
    private String parentId;
    private Integer safetyWay;
    private Integer registerWay;
    private Integer secrecy;
    private String lng;
    private String lat;
    private Integer ptzType;

    /** 备注 */
    private String remark;

    // ==================== 共享状态 / 目录推送 ====================

    /** 是否启用共享 */
    @Column(columnDefinition = "bool default true")
    private Boolean enabled = true;

    /** 目录推送状态 */
    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "varchar(16) default 'PENDING'")
    private GbPushStatusEnum pushStatus = GbPushStatusEnum.PENDING;

    /** 最近推送时间 */
    private Date lastPushTime;

    /** 最近推送错误信息 */
    private String pushError;

    private Date syncTime;
}
