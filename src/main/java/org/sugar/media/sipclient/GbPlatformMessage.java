package org.sugar.media.sipclient;

import cn.hutool.core.lang.UUID;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.sipserver.SipServer;
import org.sugar.media.sipserver.utils.SipLogRecorder;

import javax.sip.ListeningPoint;
import javax.sip.SipProvider;
import javax.sip.address.Address;
import javax.sip.address.AddressFactory;
import javax.sip.address.SipURI;
import javax.sip.header.*;
import javax.sip.message.MessageFactory;
import javax.sip.message.Request;
import java.util.List;

/**
 * Date:2026/09/11 17:20:47
 * Author：Tobin
 * Description:
 */
@Component
@Slf4j
public class GbPlatformMessage {

    @Resource
    private SipLogRecorder sipLogRecorder;

    public void keepalive(GbPlatformSession session) throws Exception {

        GbPlatformModel platform = session.getPlatform();

        SipProvider provider = SipServer.udpSipProvider();

        AddressFactory addressFactory =
                SipServer.getSipFactory().createAddressFactory();

        HeaderFactory headerFactory =
                SipServer.getSipFactory().createHeaderFactory();

        MessageFactory messageFactory =
                SipServer.getSipFactory().createMessageFactory();

        String platformId = platform.getPlatformId();

        String requestUri =
                "sip:" + platformId
                        + "@"
                        + platform.getServerIp()
                        + ":"
                        + platform.getServerPort();

        SipURI requestSipUri =
                (SipURI) addressFactory.createURI(requestUri);

        CallIdHeader callIdHeader =
                provider.getNewCallId();

        long cseq = session.nextCSeq();

        CSeqHeader cSeqHeader =
                headerFactory.createCSeqHeader(
                        cseq,
                        Request.MESSAGE
                );

        FromHeader fromHeader =
                headerFactory.createFromHeader(
                        addressFactory.createAddress(
                                "<sip:" + platform.getDeviceId()
                                        + "@" + platform.getDomain() + ">"
                        ),
                        UUID.randomUUID().toString()
                );

        ToHeader toHeader =
                headerFactory.createToHeader(
                        addressFactory.createAddress(
                                "<sip:" + platformId
                                        + "@" + platform.getDomain() + ">"
                        ),
                        null
                );

        ViaHeader viaHeader =
                headerFactory.createViaHeader(
                        SipServer.udpSipProvider()
                                .getListeningPoint(ListeningPoint.UDP)
                                .getIPAddress(),
                        SipServer.udpSipProvider()
                                .getListeningPoint(ListeningPoint.UDP)
                                .getPort(),
                        ListeningPoint.UDP,
                        null
                );

        MaxForwardsHeader maxForwards =
                headerFactory.createMaxForwardsHeader(70);

        Request request =
                messageFactory.createRequest(
                        requestSipUri,
                        Request.MESSAGE,
                        callIdHeader,
                        cSeqHeader,
                        fromHeader,
                        toHeader,
                        List.of(viaHeader),
                        maxForwards
                );

        // Contact
        SipURI contactUri =
                addressFactory.createSipURI(
                        platform.getDeviceId(),
                        SipServer.udpSipProvider()
                                .getListeningPoint(ListeningPoint.UDP)
                                .getIPAddress()
                );

        contactUri.setPort(
                SipServer.udpSipProvider()
                        .getListeningPoint(ListeningPoint.UDP)
                        .getPort()
        );

        Address contactAddress =
                addressFactory.createAddress(contactUri);

        ContactHeader contactHeader =
                headerFactory.createContactHeader(contactAddress);

        request.addHeader(contactHeader);

        // Content-Type
        ContentTypeHeader contentTypeHeader =
                headerFactory.createContentTypeHeader(
                        "Application",
                        "MANSCDP+xml"
                );

        String body = """
                <?xml version="1.0" encoding="GB2312"?>
                <Notify>
                    <CmdType>Keepalive</CmdType>
                    <SN>%d</SN>
                    <DeviceID>%s</DeviceID>
                    <Status>OK</Status>
                    <Info>
                    </Info>
                </Notify>
                """.formatted(session.nextKeepaliveSn(),platform.getDeviceId());

        request.setContent(
                body,
                contentTypeHeader
        );

        provider.sendRequest(request);

        log.info(
                "发送GB28181 Keepalive: platform={}, device={}, interval={}s",
                platformId,
                platform.getDeviceId(),
                session.getKeepaliveInterval()
        );
        sipLogRecorder.platform(platform, "OUT", "MESSAGE", "心跳保活(Keepalive)",
                null, "INFO", body, null);
    }
}