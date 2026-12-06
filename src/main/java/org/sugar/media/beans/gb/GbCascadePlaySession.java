package org.sugar.media.beans.gb;

import lombok.Data;

/**
 * 级联点播会话。
 *
 * 上级平台通过 INVITE 点播本平台通道时创建，
 * 记录「本平台 -> 上级平台」这一路 PS-RTP 推流的上下文，
 * 供 ACK / BYE 时定位并调用 ZLM stopSendRtp 使用。
 */
@Data
public class GbCascadePlaySession {

    /** SIP Call-ID，BYE 时按此定位会话 */
    private String callId;

    /** 上级平台分配的 SSRC（INVITE SDP 的 y=），也是推流所用的 SSRC */
    private String ssrc;

    /** 上级平台接收 RTP 的地址 */
    private String dstIp;
    private Integer dstPort;

    /** ZLM 上的流标识（来源 app/stream） */
    private String app;
    private String stream;

    /** 流所在的 ZLM 节点 */
    private Long nodeId;

    /** ZLM startSendRtp 返回的本地发送端口（200 OK SDP 用） */
    private Integer localPort;

    /** 被点播的通道编码（共享编号） */
    private String channelCode;

    /** 通道来源类型（GB / PROXY / LIVE） */
    private String sourceType;

    /** 来源记录 ID */
    private Long sourceId;

    private Long tenantId;

    /** 上级平台国标编号（From 头 user），即日志里的 deviceId */
    private String platformId;

    /** 命中的上级平台配置数据库主键，BYE/日志溯源用 */
    private Long platformDbId;

    /** 命中的上级平台名称，日志冗余展示用 */
    private String platformName;

    /** 会话创建时间 */
    private long createdAt;
}
