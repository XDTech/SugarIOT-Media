package org.sugar.media.beans.gb;

import java.util.Date;

import lombok.Data;
import org.sugar.media.enums.NetworkEnum;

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

    /** 网络类型：public_net / private_net */
    private NetworkEnum netType;

    private String username;

    /** 运行态注册状态：online / offline / registering / error / disabled（非数据库字段） */
    private String registerStatus;

    /** 已共享给该上级平台的通道数（运行时统计，非数据库字段） */
    private long channelCount;

    /** 最后注册时间（运行态，非数据库字段） */
    private String lastRegisterTime;

}

