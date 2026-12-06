package org.sugar.media.beans.gb;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量操作结果：每个通道独立校验，返回成功/失败明细。
 */
@Data
public class GbBatchResultBean {

    private int success;
    private int fail;
    private List<GbBatchFailItem> failures = new ArrayList<>();

    public void addSuccess() {
        success++;
    }

    public void addFail(String sourceType, Long sourceId, String channelName, String reason) {
        fail++;
        GbBatchFailItem item = new GbBatchFailItem();
        item.setSourceType(sourceType);
        item.setSourceId(sourceId);
        item.setChannelName(channelName);
        item.setReason(reason);
        failures.add(item);
    }

    @Data
    public static class GbBatchFailItem {
        private String sourceType;
        private Long sourceId;
        private String channelName;
        private String reason;
    }
}
