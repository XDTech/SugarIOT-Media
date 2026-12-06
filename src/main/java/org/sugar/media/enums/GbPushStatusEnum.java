package org.sugar.media.enums;

/**
 * 共享通道的目录推送状态。与媒体在线状态相互独立。
 */
public enum GbPushStatusEnum {

    /** 待推送（上级平台离线或新增后尚未推送） */
    PENDING,

    /** 推送中 */
    PUSHING,

    /** 推送成功 */
    SUCCESS,

    /** 推送失败 */
    FAILED,

    /** 待删除（取消共享时上级离线，待其恢复后补发删除通知） */
    DELETING;

    public String label() {
        return switch (this) {
            case PENDING -> "待推送";
            case PUSHING -> "推送中";
            case SUCCESS -> "推送成功";
            case FAILED -> "推送失败";
            case DELETING -> "待删除";
        };
    }
}
