package org.sugar.media.beans.gb;

import lombok.Data;
import org.sugar.media.enums.GbChannelSourceTypeEnum;
import org.sugar.media.enums.GbPushStatusEnum;

import java.util.Date;

/**
 * (GbPlatformChannel)表实体类
 *
 * @author Tobin
 * @since 2026-09-13 12:24:56
 */
@Data
public class GbPlatformChannelBean {

    private Long id;
    private Long platformId;
    private Long tenantId;

    /** 来源类型 */
    private GbChannelSourceTypeEnum sourceType;
    /** 来源类型展示名 */
    private String sourceTypeLabel;
    /** 来源记录 ID */
    private Long sourceId;

    private String channelCode;
    private String channelName;
    private String manufacturer;
    private String model;
    private String owner;
    private String civilCode;
    private String address;
    private String lng;
    private String lat;
    private Integer parental;
    private String parentId;
    private Integer safetyWay;
    private Integer registerWay;
    private Integer secrecy;
    private Integer ptzType;
    private String remark;

    /** 是否启用 */
    private Boolean enabled;
    /** 目录推送状态 */
    private GbPushStatusEnum pushStatus;
    private Date lastPushTime;
    private String pushError;

    private Date syncTime;
    private Date createdAt;
    private Date updatedAt;

    // ==================== 本地通道只读信息（由统一解析服务填充） ====================
    private String localChannelName;
    private String localChannelCode;
    private String localDeviceName;
    private String deviceName;
    private String deviceCode;
    private String mediaServer;
    private String onlineStatus;
    private String app;
    private String stream;
}
