package org.sugar.media.enums;

/**
 * 录像清理任务执行状态。
 */
public enum CleanupStatusEnum {
    /** 执行中 */
    RUNNING,
    /** 全部成功 */
    SUCCESS,
    /** 部分成功（存在删除失败） */
    PARTIAL,
    /** 执行失败 */
    FAILED
}
