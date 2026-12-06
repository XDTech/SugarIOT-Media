package org.sugar.media.sipclient;

import jakarta.annotation.Resource;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Service;

/**
 * Date:2026/09/11 08:57:20
 * Author：Tobin
 * Description:
 */

@Service
public class GbPlatformStarter implements CommandLineRunner {
    @Resource
    private GbPlatformManager platformManager;

    @Resource
    private GbPlatformRegister platformRegister;

    @Override
    public void run(String... args) {

        platformManager.loadPlatforms();

        // 向所有已启用的上级平台发送 REGISTER。
        // 设置 lastRegisterAttemptTime，让自动重连任务知道注册请求已发出，避免在 401/200
        // 响应回来前重复发起注册造成注册风暴。
        long now = System.currentTimeMillis();
        platformManager.getSessions().forEach(s -> {
            if (s.getPlatform() == null || Boolean.FALSE.equals(s.getPlatform().getEnabled())) {
                return;
            }
            s.setLastRegisterAttemptTime(now);
            String callId = platformRegister.register(s);
            if (callId == null || callId.isEmpty()) {
                return;
            }
            platformManager.bindCallId(s);
        });
    }
}
