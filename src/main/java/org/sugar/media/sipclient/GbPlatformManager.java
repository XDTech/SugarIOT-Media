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

    /**
     * 按平台数据库主键获取会话（未注册过则返回 null）。
     */
    public GbPlatformSession getSession(Long platformId) {
        return sessions.get(platformId);
    }

    /**
     * 获取或创建会话。
     * <p>
     * 新增平台无需重启服务即可注册；编辑平台后同步刷新会话里的平台配置引用，
     * 确保后续注册使用最新的 IP / 端口 / 认证信息。
     */
    public GbPlatformSession getOrCreateSession(GbPlatformModel platform) {
        GbPlatformSession session = sessions.get(platform.getId());
        if (session == null) {
            session = new GbPlatformSession(platform);
            session.setKeepaliveInterval(platform.getExpires() == null ? 60 : platform.getExpires());
            sessions.put(platform.getId(), session);
        } else {
            session.setPlatform(platform);
            session.setKeepaliveInterval(platform.getExpires() == null ? 60 : platform.getExpires());
        }
        return session;
    }

    /**
     * 移除会话并清理 Call-ID 索引，用于删除平台或重启注册。
     */
    public void removeSession(Long platformId) {
        GbPlatformSession session = sessions.remove(platformId);
        if (session != null) {
            unbindCallId(session);
            callIdSessions.entrySet().removeIf(entry -> entry.getValue() == session);
        }
    }

    /**
     * 解绑 Call-ID 索引：注销/重启后旧 Call-ID 的响应应被忽略。
     */
    public void unbindCallId(GbPlatformSession session) {
        if (session.getCallId() != null) {
            unbindCallId(session.getCallId());
        }
    }

    public void unbindCallId(String callId) {
        if (callId != null) {
            callIdSessions.remove(callId);
        }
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
