package org.sugar.media.beans.gb;

import java.util.Date;

import lombok.Data;

/**
 * (GbPlatform)表实体类
 *
 * @author Tobin
 * @since 2026-09-11 09:09:00
 */
@Data
public class GbPlatformBean {


    private Long id;

    private String name;

    private String deviceId;

    private String domain;

    private Boolean enabled;

    private Integer expires;

    private String manufacturer;

    private String password;

    private String platformId;

    private String serverIp;

    private Integer serverPort;

    private Long tenantId;

    private String transport;

    private String username;


}

