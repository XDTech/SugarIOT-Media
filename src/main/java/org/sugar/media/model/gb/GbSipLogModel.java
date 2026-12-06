package org.sugar.media.model.gb;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.GenericGenerator;

import java.util.Date;

/**
 * 国标 SIP 通信日志。
 *
 * 按设备国标编号记录收发报文、响应码与原始报文摘要，用于设备信息弹窗的「日志」页签。
 * 写入点集中在 sipserver 包的请求/响应处理器，按设备所属租户隔离。
 */
@Data
@Entity
@Table(name = "gb_sip_log", schema = "public", indexes = {
        @Index(name = "idx_gsl_tenant", columnList = "tenantId"),
        @Index(name = "idx_gsl_device", columnList = "deviceId"),
        @Index(name = "idx_gsl_platform", columnList = "platformId"),
        @Index(name = "idx_gsl_created", columnList = "createdAt")
})
@DynamicInsert
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class GbSipLogModel {

    @Id
    @GeneratedValue(generator = "snowFlakeId")
    @GenericGenerator(name = "snowFlakeId", strategy = "org.sugar.media.utils.SnowflakeId")
    private Long id;

    @CreationTimestamp
    private Date createdAt;

    /** 设备所属租户（按国标编号反查设备得到，级联平台消息可能为空） */
    private Long tenantId;

    /** 对端国标编号（设备或上级平台编号） */
    private String deviceId;

    /** 对端名称，冗余便于展示 */
    private String deviceName;

    /** 级联平台主键（非空表示这是一条级联平台日志，设备日志为空） */
    private Long platformId;

    /** 级联平台名称，冗余便于展示 */
    private String platformName;

    /** 方向：IN=收到对端消息，OUT=本平台发出消息 */
    private String direction;

    /** 消息类型：REGISTER / MESSAGE / INVITE / BYE / ACK / CATALOG / HEARTBEAT / RESPONSE 等 */
    private String messageType;

    /** 中文事件摘要，如「设备注册」「心跳上报」「目录查询」 */
    private String event;

    /** SIP 响应码（响应类消息才有） */
    private Integer statusCode;

    /** 结果：SUCCESS / FAIL / INFO */
    private String result;

    /** 原始报文摘要（SIP 头 + MANSCDP XML），截断保存 */
    @Column(columnDefinition = "text")
    private String detail;

    private String callId;

    private String remoteHost;

    private Integer remotePort;
}
