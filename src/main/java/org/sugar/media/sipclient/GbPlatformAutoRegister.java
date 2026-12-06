package org.sugar.media.sipclient;

import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.sipserver.utils.SipLogRecorder;

/**
 * 上级平台离线自动重注册。
 *
 * <p>注册是否成功由 sipclient 会话的 registered 标志维护（收到注册 200 OK 时置 true）。
 * 网络抖动、上级平台重启、本机重启等都会让会话回到未注册状态，而心跳任务只对
 * 已注册会话生效，离线后不会自行恢复。本任务定期扫描所有平台会话，对处于离线
 * 状态且已启用的平台重新发起 REGISTER。</p>
 *
 * <p>注意：REGISTER 的 401/200 响应是异步回来的，必须节流。否则每轮扫描都重发
 * 会导致注册风暴、Call-ID 与响应错配。这里用 lastRegisterAttemptTime 控制最小重试间隔。</p>
 */
@Component
@Slf4j
public class GbPlatformAutoRegister {

    /** 扫描周期：10 秒 */
    public static final long SCAN_INTERVAL_MS = 10_000L;
    /** 同一平台两次注册尝试的最小间隔，留给 401 认证与 200 响应足够时间 */
    public static final long RETRY_INTERVAL_MS = 30_000L;

    @Resource
    private GbPlatformManager platformManager;

    @Resource
    private GbPlatformRegister platformRegister;

    @Resource
    private SipLogRecorder sipLogRecorder;

    @Scheduled(fixedDelay = SCAN_INTERVAL_MS)
    public void retryOfflinePlatforms() {
        long now = System.currentTimeMillis();
        for (GbPlatformSession session : platformManager.getSessions()) {
            try {
                retryOne(session, now);
            } catch (Exception e) {
                log.error("GB28181 自动重注册异常, platform={}",
                        session.getPlatform() == null ? null : session.getPlatform().getPlatformId(), e);
            }
        }
    }

    private void retryOne(GbPlatformSession session, long now) {
        GbPlatformModel platform = session.getPlatform();
        if (platform == null || Boolean.FALSE.equals(platform.getEnabled())) {
            return;
        }
        // 已注册 / 正在注销 / 注册请求刚发出未到响应窗口，均不重复触发
        if (session.isRegistered() || session.isUnregistering()) {
            return;
        }
        if (now - session.getLastRegisterAttemptTime() < RETRY_INTERVAL_MS) {
            return;
        }

        // 记录本次尝试时间（reset 不清空），先解绑旧 Call-ID，避免旧响应误更新运行态
        session.setLastRegisterAttemptTime(now);
        String oldCallId = session.getCallId();
        if (StrUtil.isNotBlank(oldCallId)) {
            platformManager.unbindCallId(oldCallId);
        }
        session.reset();

        String callId = platformRegister.register(session);
        if (StrUtil.isBlank(callId)) {
            session.setLastRegisterError("自动重注册失败，REGISTER 发送异常");
            sipLogRecorder.platform(platform, "OUT", "REGISTER", "自动重注册发送失败",
                    null, "FAIL", null, null);
            log.warn("GB28181 自动重注册发送失败, platform={}", platform.getPlatformId());
            return;
        }
        platformManager.bindCallId(session);
        sipLogRecorder.platform(platform, "OUT", "REGISTER", "离线自动重注册",
                null, "INFO", "callId=" + callId, callId);
        log.info("GB28181 离线自动重注册已提交: platform={}, callId={}", platform.getPlatformId(), callId);
    }
}
