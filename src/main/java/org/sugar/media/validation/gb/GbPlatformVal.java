package org.sugar.media.validation.gb;

import java.util.Date;

import lombok.Data;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.groups.Default;

/**
 * (GbPlatform)表验证类
 *
 * @author Tobin
 * @since 2026-09-11 09:09:00
 */
@Data
public class GbPlatformVal {

    //@NotBlank(message = "username can not be null")
    //private String username;

    @NotNull(message = "id can not be null", groups = Update.class)
    private Long id;

    private String deviceId;

    private String name;

    private String domain;

    private Boolean enabled;

    private Integer expires;

    private String password;

    private String platformId;

    private String serverIp;

    private Integer serverPort;

    private Long tenantId;

    private String transport;

    private String username;

    private String manufacturer;


    public interface Create extends Default {

    }

    public interface Update extends Default {

    }

}

