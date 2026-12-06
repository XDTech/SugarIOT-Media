package org.sugar.media.model.gb;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.UpdateTimestamp;
import org.sugar.media.enums.NetworkEnum;

import java.util.Date;


@Data
@Entity
@Table(name = "gb_platform", schema = "public", indexes = {@Index(name = "idx_device_tenantId", columnList = "tenantId")})
// 1.表名 2.模式
@DynamicInsert
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"}) // 忽略  lazy 层级/为空 时候的引用
public class GbPlatformModel {

    // ==========基础字段========
    @Id
    @GeneratedValue(generator = "snowFlakeId")
    @GenericGenerator(name = "snowFlakeId", strategy = "org.sugar.media.utils.SnowflakeId")
    @Column(name = "id")
    private Long id;

    @NotNull
    private Long tenantId;// 租户id

    @CreationTimestamp
    private Date createdAt;

    @UpdateTimestamp
    private Date updatedAt;


    // 平台名称
    private String name;


    /**
     * 设备制造商
     */
    private String manufacturer;
    /**
     * 对方28181平台ID
     */
    private String platformId;

    /**
     * 对方SIP服务器IP
     */
    private String serverIp;

    /**
     * 对方SIP端口
     */
    private Integer serverPort;

    /**
     * 对方域
     */
    private String domain;

    /**
     * 我方注册到对方时使用的ID
     */
    private String deviceId;

    /**
     * 用户名
     */
    private String username;

    /**
     * 密码
     */
    private String password;

    /**
     * 注册有效期（秒）
     */
    private Integer expires = 36;

    /**
     * UDP / TCP
     */
    private String transport = "UDP";

    /**
     * 是否启用
     */
    private Boolean enabled = true;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "varchar(255) default 'private_net'")
    private NetworkEnum netType = NetworkEnum.private_net;
}
