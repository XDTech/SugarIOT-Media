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
    private GbPlatformModel platform;

    private long cseq = 1;

    private String callId;

    private String fromTag;

    private String realm;

    private String nonce;

    private boolean registered;

    private int keepaliveInterval;       // 秒
    private long lastKeepaliveTime;      // ms


    private long keepaliveSn = 0;

    /** 最近一次注册成功时间（ms），0 表示尚未注册成功过 */
    private long lastRegisterTime;

    /** 最近一次注册失败原因（SIP 状态码 + 原因） */
    private String lastRegisterError;

    /** 正在注销：区分注销 200 OK 与注册 200 OK，避免被误判为注册成功 */
    private boolean unregistering;

    /**
     * 最近一次发起 REGISTER 的时间（ms），用于自动重连节流。
     * 与 lastRegisterTime（成功时间）区分：请求发出后 401/200 是异步返回，
     * 必须等一段时间再重试，否则会重复发 REGISTER 造成注册风暴。
     * reset() 不会清空该字段，保证重连间隔连续。
     */
    private long lastRegisterAttemptTime;

    public long nextKeepaliveSn() {
        return ++keepaliveSn;
    }
    public GbPlatformSession(GbPlatformModel platform) {
        this.platform = platform;
    }

    /**
     * 重启注册时清空会话状态：使用新的 Call-ID / From-Tag / CSeq 重新建立注册会话。
     */
    public void reset() {
        this.cseq = 1;
        this.callId = null;
        this.fromTag = null;
        this.realm = null;
        this.nonce = null;
        this.registered = false;
        this.unregistering = false;
        this.keepaliveSn = 0;
        this.lastKeepaliveTime = 0;
        this.lastRegisterTime = 0;
        this.lastRegisterError = null;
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
