package org.sugar.media.enums;

/**
 * 国标级联共享通道的来源类型。
 *
 * 三种来源分别存储在不同的业务表中，共享关系通过 sourceType + sourceId 组合定位，
 * 不同表可能存在相同主键，因此不能只靠 sourceId。
 */
public enum GbChannelSourceTypeEnum {

    /** GB28181 RTP：m_gb_device_channel */
    GB,

    /** 拉流代理：m_stream_pull */
    PROXY,

    /** 直播：m_stream_push */
    LIVE;

    /** 前端展示名称 */
    public String label() {
        return switch (this) {
            case GB -> "GB28181 RTP";
            case PROXY -> "Proxy";
            case LIVE -> "Live";
        };
    }

    /** 与旧 AppEnum 的兼容映射 */
    public AppEnum toAppEnum() {
        return switch (this) {
            case GB -> AppEnum.rtp;
            case PROXY -> AppEnum.proxy;
            case LIVE -> AppEnum.live;
        };
    }

    public static GbChannelSourceTypeEnum fromAppEnum(AppEnum app) {
        if (app == null) {
            return GB;
        }
        return switch (app) {
            case proxy -> PROXY;
            case live -> LIVE;
            default -> GB;
        };
    }
}
