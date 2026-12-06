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
public class GbPlatformStarter {
    @Resource
    private GbPlatformManager platformManager;

    @Resource
    private GbPlatformRegister platformRegister;

    public void run() {

        platformManager.loadPlatforms();

        // 2. 向所有上级平台发送 REGISTER

        platformManager.getSessions().forEach(s -> {
            String callId = platformRegister.register(s);
            s.setCallId(callId);
            platformManager.bindCallId(s);

        });
    }
}
