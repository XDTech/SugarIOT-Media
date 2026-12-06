package org.sugar.media.sipclient;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.repository.gb.GbPlatformRepo;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Date:2026/09/11 08:55:55
 * Author：Tobin
 * Description:管理连接的session
 */

@Service
@Slf4j
public class GbPlatformManager {
    @Resource
    private GbPlatformRepo gbPlatformRepository;

    private final Map<Long, GbPlatformSession> sessions = new ConcurrentHashMap<>();

    /**
     * Call-ID -> Session
     * <p>
     * 用于收到 SIP Response 后，根据 Call-ID
     * 找到是哪一个上级平台发起的 REGISTER
     */
    private final Map<String, GbPlatformSession> callIdSessions = new ConcurrentHashMap<>();

    /**
     * 加载数据库中的平台
     */
    public void loadPlatforms() {

        List<GbPlatformModel> platforms = gbPlatformRepository.findAll();

        for (GbPlatformModel platform : platforms) {

            GbPlatformSession session = new GbPlatformSession(platform);
            session.setKeepaliveInterval(platform.getExpires());

            sessions.put(platform.getId(), session);

            log.info("加载GB28181平台: {} {}:{}", platform.getPlatformId(), platform.getServerIp(), platform.getServerPort());
        }
    }

    public Collection<GbPlatformSession> getSessions() {
        return sessions.values();
    }

    public void bindCallId(GbPlatformSession session) {

        if (session.getCallId() != null) {

            callIdSessions.put(session.getCallId(), session);
        }
    }

    public GbPlatformSession getSessionByCallId(String callId) {


        callIdSessions.keySet().forEach(key -> {
            log.info("session key = {}", key);
        });
        return callIdSessions.get(callId);
    }


    public GbPlatformSession getSessionByDeviceId(String deviceId) {

        GbPlatformSession gbPlatformSession = null;

        for (GbPlatformSession session : this.getSessions()) {
            GbPlatformModel platform = session.getPlatform();

            if (platform.getDeviceId().equals(deviceId)) {

                gbPlatformSession = session;
            }

        }

        return gbPlatformSession;

    }
}
