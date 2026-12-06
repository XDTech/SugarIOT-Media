package org.sugar.media.sipclient;

import lombok.Data;
import org.sugar.media.model.gb.GbPlatformModel;

/**
 * Date:2026/09/11 08:47:43
 * Author：Tobin
 * Description:单个session
 */

@Data
public class GbPlatformSession {
    private final GbPlatformModel platform;

    private long cseq = 1;

    private String callId;

    private String fromTag;

    private String realm;

    private String nonce;

    private boolean registered;

    private int keepaliveInterval;       // 秒
    private long lastKeepaliveTime;      // ms


    private long keepaliveSn = 0;

    public long nextKeepaliveSn() {
        return ++keepaliveSn;
    }
    public GbPlatformSession(GbPlatformModel platform) {
        this.platform = platform;
    }

    public boolean needKeepalive() {
        if (!registered) {
            return false;
        }

        long now = System.currentTimeMillis();

        return now - lastKeepaliveTime >= keepaliveInterval * 1000L;
    }

    public void markKeepalive() {
        this.lastKeepaliveTime = System.currentTimeMillis();
    }


    public long nextCSeq() {
        return cseq++;
    }
}
