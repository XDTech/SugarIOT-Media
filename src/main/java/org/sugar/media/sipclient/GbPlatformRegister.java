package org.sugar.media.sipclient;

import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.sipserver.SipServer;
import org.sugar.media.sipserver.utils.SipDigestUtils;
import org.sugar.media.sipserver.utils.SipLogRecorder;

import javax.sip.ClientTransaction;
import javax.sip.ListeningPoint;
import javax.sip.SipFactory;
import javax.sip.SipProvider;
import javax.sip.address.Address;
import javax.sip.address.AddressFactory;
import javax.sip.address.SipURI;
import javax.sip.header.*;
import javax.sip.message.MessageFactory;
import javax.sip.message.Request;

import java.util.ArrayList;
import java.util.List;


/**
 * Date:2026/09/11 08:53:36
 * Author：Tobin
 * Description:管理客户端注册信息
 */

@Component
@Slf4j
public class GbPlatformRegister {

    @Resource
    private SipLogRecorder sipLogRecorder;

    private Request createRegisterRequest(GbPlatformSession session, SipProvider provider) throws Exception {
        return createRegisterRequest(session, provider, null);
    }

    /**
     * @param expiresOverride 非空时覆盖注册有效期；注销时传 0
     */
    private Request createRegisterRequest(GbPlatformSession session, SipProvider provider, Integer expiresOverride) throws Exception {

        GbPlatformModel platform = session.getPlatform();

        SipFactory sipFactory = SipServer.getSipFactory();

        AddressFactory addressFactory = sipFactory.createAddressFactory();

        HeaderFactory headerFactory = sipFactory.createHeaderFactory();

        MessageFactory messageFactory = sipFactory.createMessageFactory();

        // ==========================================
        // ListeningPoint
        // ==========================================

        ListeningPoint lp = provider.getListeningPoint(ListeningPoint.UDP);

        if (lp == null) {
            throw new IllegalStateException("SIP UDP ListeningPoint 尚未启动");
        }

        // ==========================================
        // Request-URI
        // ==========================================

        SipURI requestUri = addressFactory.createSipURI(platform.getPlatformId(), platform.getServerIp() + ":" + platform.getServerPort());

        // ==========================================
        // Call-ID
        //
        // 第一次创建
        // 后续 REGISTER 使用相同 Call-ID
        // ==========================================

        CallIdHeader callIdHeader;

        if (session.getCallId() == null) {

            callIdHeader = provider.getNewCallId();

            session.setCallId(callIdHeader.getCallId());

        } else {

            callIdHeader = headerFactory.createCallIdHeader(session.getCallId());
        }

        // ==========================================
        // CSeq
        // ==========================================

        CSeqHeader cSeqHeader = headerFactory.createCSeqHeader(session.nextCSeq(), Request.REGISTER);

        // ==========================================
        // From
        // ==========================================

        SipURI fromUri = addressFactory.createSipURI(platform.getDeviceId(), platform.getDomain());

        Address fromAddress = addressFactory.createAddress(fromUri);

        // 第一次生成 From Tag
        String fromTag = session.getFromTag();

        if (fromTag == null) {

            fromTag = UUID.randomUUID().toString().replace("-", "");

            session.setFromTag(fromTag);
        }

        FromHeader fromHeader = headerFactory.createFromHeader(fromAddress, fromTag);

        // ==========================================
        // To
        // ==========================================

        SipURI toUri = addressFactory.createSipURI(platform.getDeviceId(), platform.getDomain());

        Address toAddress = addressFactory.createAddress(toUri);

        ToHeader toHeader = headerFactory.createToHeader(toAddress, null);

        // ==========================================
        // Via
        // ==========================================

        ViaHeader viaHeader = headerFactory.createViaHeader(lp.getIPAddress(), lp.getPort(), ListeningPoint.UDP, null);
        viaHeader.setRPort();
        List<ViaHeader> viaHeaders = new ArrayList<>();
        viaHeaders.add(viaHeader);

        // ==========================================
        // Max-Forwards
        // ==========================================

        MaxForwardsHeader maxForwards = headerFactory.createMaxForwardsHeader(70);

        // ==========================================
        // 创建 REGISTER
        // ==========================================

        Request request = messageFactory.createRequest(requestUri, Request.REGISTER, callIdHeader, cSeqHeader, fromHeader, toHeader, viaHeaders, maxForwards);

        // ==========================================
        // Contact
        // ==========================================

        SipURI contactUri = addressFactory.createSipURI(platform.getDeviceId(), lp.getIPAddress() + ":" + lp.getPort());

        Address contactAddress = addressFactory.createAddress(contactUri);

        ContactHeader contactHeader = headerFactory.createContactHeader(contactAddress);

        request.addHeader(contactHeader);

        // ==========================================
        // Expires
        // ==========================================

        int expires = expiresOverride != null ? expiresOverride : (platform.getExpires() == null ? 60 : platform.getExpires());
        ExpiresHeader expiresHeader = headerFactory.createExpiresHeader(expires);

        request.addHeader(expiresHeader);

        return request;
    }

    /**
     * 向上游 GB28181 平台发送 REGISTER
     */
    public String register(GbPlatformSession session) {

        try {

            SipProvider provider = SipServer.udpSipProvider();

            if (provider == null) {
                throw new IllegalStateException("SIP UDP Provider 尚未启动");
            }

            Request request = createRegisterRequest(session, provider);

            log.info("向GB28181平台发送REGISTER: {} {}:{}", session.getPlatform().getPlatformId(), session.getPlatform().getServerIp(), session.getPlatform().getServerPort());

            log.debug("REGISTER:\n{}", request);

            ClientTransaction transaction = provider.getNewClientTransaction(request);

            transaction.sendRequest();

            log.info("GB28181 REGISTER 已发送: platform={}, callId={}", session.getPlatform().getPlatformId(), session.getCallId());
            sipLogRecorder.platform(session.getPlatform(), "OUT", "REGISTER", "向上级平台注册",
                    null, "INFO", request.toString(), session.getCallId());

            return session.getCallId();

        } catch (Exception e) {

            log.error("GB28181 REGISTER失败: {}", session.getPlatform().getPlatformId(), e);
            sipLogRecorder.platform(session.getPlatform(), "OUT", "REGISTER", "注册发送失败: " + e.getMessage(),
                    null, "FAIL", e.toString(), session.getCallId());
            return "";
        }
    }

    /**
     * 收到 401 后携带 Digest 认证重新注册。
     */
    public void registerWithAuth(GbPlatformSession session) {
        GbPlatformModel platform = session.getPlatform();
        registerWithAuth(session, platform.getExpires() == null ? 60 : platform.getExpires());
    }

    /**
     * 注销时收到 401：携带认证重发 Expires:0 的 REGISTER，不能走普通注册的 Expires。
     */
    public void unregisterWithAuth(GbPlatformSession session) {
        registerWithAuth(session, 0);
    }

    private void registerWithAuth(GbPlatformSession session, int expires) {

        try {

            SipProvider provider = SipServer.udpSipProvider();

            if (provider == null) {
                throw new IllegalStateException("SIP UDP Provider 尚未启动");
            }

            Request request = createRegisterRequest(session, provider, expires);

            addAuthorizationHeader(request, session);

            GbPlatformModel platform = session.getPlatform();

            // ==========================================
            // 发送
            // ==========================================

            log.info("重新发送认证 REGISTER: platform={}, expires={}, cseq={}, callId={}",
                    platform.getPlatformId(), expires,
                    ((CSeqHeader) request.getHeader(CSeqHeader.NAME)).getSeqNumber(), session.getCallId());

            log.debug("REGISTER:\n{}", request);

            sipLogRecorder.platform(platform, "OUT", "REGISTER",
                    expires == 0 ? "注销认证 REGISTER" : "认证 REGISTER",
                    null, "INFO", request.toString(), session.getCallId());

            ClientTransaction transaction = provider.getNewClientTransaction(request);

            transaction.sendRequest();

        } catch (Exception e) {

            log.error("认证 REGISTER 发送失败: platform={}", session.getPlatform().getPlatformId(), e);
            sipLogRecorder.platform(session.getPlatform(), "OUT", "REGISTER", "认证 REGISTER 发送失败: " + e.getMessage(),
                    null, "FAIL", e.toString(), session.getCallId());
        }
    }

    /**
     * 向上级平台注销：REGISTER + Expires:0，复用原 Call-ID / From-Tag 并递增 CSeq。
     * 若尚未建立注册会话则无需发送，直接标记为离线。
     */
    public String unregister(GbPlatformSession session) {

        try {

            if (session.getCallId() == null) {
                session.setRegistered(false);
                session.setUnregistering(false);
                session.setLastKeepaliveTime(0);
                return "";
            }

            SipProvider provider = SipServer.udpSipProvider();

            if (provider == null) {
                throw new IllegalStateException("SIP UDP Provider 尚未启动");
            }

            Request request = createRegisterRequest(session, provider, 0);

            if (StrUtil.isNotBlank(session.getRealm()) && StrUtil.isNotBlank(session.getNonce())) {
                addAuthorizationHeader(request, session);
            }

            // 标记注销中：SipEventListener 收到 200 OK 时不能按注册成功处理
            session.setUnregistering(true);

            ClientTransaction transaction = provider.getNewClientTransaction(request);

            transaction.sendRequest();

            session.setRegistered(false);
            session.setLastKeepaliveTime(0);

            log.info("GB28181 注销 REGISTER 已发送: platform={}, callId={}",
                    session.getPlatform().getPlatformId(), session.getCallId());
            sipLogRecorder.platform(session.getPlatform(), "OUT", "REGISTER", "向上级平台注销",
                    null, "INFO", request.toString(), session.getCallId());

            return session.getCallId();

        } catch (Exception e) {

            session.setUnregistering(false);
            log.error("GB28181 注销失败: {}", session.getPlatform().getPlatformId(), e);
            sipLogRecorder.platform(session.getPlatform(), "OUT", "REGISTER", "注销发送失败: " + e.getMessage(),
                    null, "FAIL", e.toString(), session.getCallId());
            return "";
        }
    }

    private void addAuthorizationHeader(Request request, GbPlatformSession session) throws Exception {

        GbPlatformModel platform = session.getPlatform();

        String uri = request.getRequestURI().toString();

        String response = SipDigestUtils.createResponse(platform.getDeviceId(), session.getRealm(), platform.getPassword(), Request.REGISTER, uri, session.getNonce());

        HeaderFactory headerFactory = SipServer.getSipFactory().createHeaderFactory();

        AuthorizationHeader authorizationHeader = headerFactory.createAuthorizationHeader("Digest");

        authorizationHeader.setUsername(platform.getDeviceId());

        authorizationHeader.setRealm(session.getRealm());

        authorizationHeader.setNonce(session.getNonce());

        authorizationHeader.setURI((SipURI) request.getRequestURI());

        authorizationHeader.setResponse(response);

        authorizationHeader.setAlgorithm("MD5");

        request.addHeader(authorizationHeader);
    }
}
