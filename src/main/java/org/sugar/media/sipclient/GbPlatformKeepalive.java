package org.sugar.media.sipclient;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Date:2026/09/11 17:20:02
 * Author：Tobin
 * Description:
 */
@Component
@Slf4j
public class GbPlatformKeepalive {

    @Resource
    private GbPlatformManager platformManager;

    @Resource
    private GbPlatformMessage message;

    @Scheduled(fixedRate = 1000)
    public void checkKeepalive() {

        for (GbPlatformSession session : platformManager.getSessions()) {

            if (!session.isRegistered()) {
                continue;
            }

            if (!session.needKeepalive()) {
                continue;
            }

            try {
                message.keepalive(session);

                session.markKeepalive();

            } catch (Exception e) {
                log.error(
                        "GB28181 Keepalive失败, platform={}",
                        session.getPlatform().getPlatformId(),
                        e
                );
            }
        }
    }
}