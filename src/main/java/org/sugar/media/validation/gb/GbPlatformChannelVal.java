package org.sugar.media.validation.gb;

import java.util.Date;

import lombok.Data;
import org.sugar.media.enums.AppEnum;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.groups.Default;

/**
 * (GbPlatformChannel)表验证类
 *
 * @author Tobin
 * @since 2026-09-13 12:24:56
 */
@Data
public class GbPlatformChannelVal {

    //@NotBlank(message = "username can not be null")
    //private String username;

    @NotNull(message = "id can not be null", groups = Update.class)
    private Long id;

    private String address;

    /** 媒体类型：rtp / proxy / live，与 GbPlatformChannelModel.app 同类型，避免 Integer→Enum 拷贝失败 */
    private AppEnum app;

    private String channelCode;

    private String channelName;

    private String civilCode;

    private String lat;

    private String lng;

    private String manufacturer;

    private Long mediaId;

    private String model;

    private String owner;

    private String parentId;

    private Integer parental;

    private Long platformId;

    private Integer ptzType;

    private Integer registerWay;

    private Integer safetyWay;

    private Integer secrecy;

    private Date syncTime;

    private Long tenantId;


    public interface Create extends Default {

    }

    public interface Update extends Default {

    }

}

