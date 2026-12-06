package org.sugar.media.sipserver.manager;

import org.sugar.media.beans.gb.GbCascadePlaySession;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 级联点播会话管理。
 *
 * key 为 SIP Call-ID。会话在收到上级 INVITE 并完成推流后登记，
 * 收到 BYE 时移除并停止对应的 RTP 推流。
 */
@Service
public class GbCascadePlayManager {

    private final Map<String, GbCascadePlaySession> sessionsByCallId = new ConcurrentHashMap<>();

    public void register(GbCascadePlaySession session) {
        if (session == null || session.getCallId() == null) {
            return;
        }
        sessionsByCallId.put(session.getCallId(), session);
    }

    public GbCascadePlaySession get(String callId) {
        if (callId == null) {
            return null;
        }
        return sessionsByCallId.get(callId);
    }

    public GbCascadePlaySession remove(String callId) {
        if (callId == null) {
            return null;
        }
        return sessionsByCallId.remove(callId);
    }

    public List<GbCascadePlaySession> list() {
        return new ArrayList<>(sessionsByCallId.values());
    }

    public int size() {
        return sessionsByCallId.size();
    }
}
