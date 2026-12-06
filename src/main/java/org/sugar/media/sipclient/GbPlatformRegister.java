package org.sugar.media.sipclient;

import cn.hutool.core.lang.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.sipserver.SipServer;
import org.sugar.media.sipserver.utils.SipDigestUtils;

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

    private Request createRegisterRequest(GbPlatformSession session, SipProvider provider) throws Exception {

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

        ExpiresHeader expiresHeader = headerFactory.createExpiresHeader(platform.getExpires());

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

            return session.getCallId();

        } catch (Exception e) {

            log.error("GB28181 REGISTER失败: {}", session.getPlatform().getPlatformId(), e);
            return "";
        }
    }

    public void registerWithAuth(GbPlatformSession session) {

        try {

            SipProvider provider = SipServer.udpSipProvider();

            if (provider == null) {
                throw new IllegalStateException("SIP UDP Provider 尚未启动");
            }

            Request request = createRegisterRequest(session, provider);

            GbPlatformModel platform = session.getPlatform();

            // ==========================================
            // Digest
            // ==========================================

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

            // ==========================================
            // 发送
            // ==========================================

            log.info("重新发送认证 REGISTER: platform={}, cseq={}, callId={}", platform.getPlatformId(), ((CSeqHeader) request.getHeader(CSeqHeader.NAME)).getSeqNumber(), session.getCallId());

            log.debug("REGISTER:\n{}", request);

            ClientTransaction transaction = provider.getNewClientTransaction(request);

            transaction.sendRequest();

        } catch (Exception e) {

            log.error("认证 REGISTER 发送失败: platform={}", session.getPlatform().getPlatformId(), e);
        }
    }
}
