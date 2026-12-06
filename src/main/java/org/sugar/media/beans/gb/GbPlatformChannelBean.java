package org.sugar.media.beans.gb;

import java.util.Date;

import lombok.Data;

/**
 * (GbPlatformChannel)表实体类
 *
 * @author Tobin
 * @since 2026-09-13 12:24:56
 */
@Data
public class GbPlatformChannelBean {


    private Long id;

    private String address;

    private Integer app;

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


}

