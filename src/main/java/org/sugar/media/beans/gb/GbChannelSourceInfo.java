package org.sugar.media.beans.gb;

import lombok.Data;
import org.sugar.media.enums.GbChannelSourceTypeEnum;

import java.util.Date;

/**
 * 统一通道解析结果。
 *
 * 屏蔽 GB28181 RTP / Proxy / Live 三种来源业务表的差异，
 * 供未共享列表、共享配置弹窗、目录生成与点播使用。
 */
@Data
public class GbChannelSourceInfo {

    /** 来源类型 */
    private GbChannelSourceTypeEnum sourceType;

    /** 来源类型展示名 */
    private String sourceTypeLabel;

    /** 来源业务表记录 ID */
    private Long sourceId;

    /** 通道名称 */
    private String channelName;

    /** 本地通道编号（GB 为 channelCode，Proxy/Live 为 app/stream） */
    private String channelCode;

    /** 设备名称（无设备关联时为空） */
    private String deviceName;

    /** 设备编号（无设备关联时为空） */
    private String deviceCode;

    /** 厂商 */
    private String manufacturer;

    /** 型号 */
    private String model;

    /** 所有者 */
    private String owner;

    /** 行政区划代码 */
    private String civilCode;

    /** 安装地址 */
    private String address;

    /** 经度 */
    private String lng;

    /** 纬度 */
    private String lat;

    /** 在线状态：ONLINE / OFFLINE / UNKNOWN */
    private String onlineStatus;

    /** 媒体服务器名称 */
    private String mediaServer;

    /** 媒体节点 ID */
    private Long nodeId;

    /** 媒体 app（点播用） */
    private String app;

    /** 媒体 stream（点播用） */
    private String stream;

    /** 来源记录创建时间 */
    private Date createdAt;
}
