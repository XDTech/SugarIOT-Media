package org.sugar.media.validation.gb;

import lombok.Data;
import org.sugar.media.enums.GbChannelSourceTypeEnum;
import org.sugar.media.enums.GbPushStatusEnum;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.groups.Default;

import java.util.Date;

/**
 * (GbPlatformChannel)表验证类
 *
 * @author Tobin
 * @since 2026-09-13 12:24:56
 */
@Data
public class GbPlatformChannelVal {

    @NotNull(message = "id can not be null", groups = Update.class)
    private Long id;

    private Long platformId;

    /** 来源类型：GB / PROXY / LIVE */
    private GbChannelSourceTypeEnum sourceType;

    /** 来源业务表记录 ID */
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
    private Boolean enabled;
    private GbPushStatusEnum pushStatus;
    private Date syncTime;

    public interface Create extends Default {
    }

    public interface Update extends Default {
    }
}
