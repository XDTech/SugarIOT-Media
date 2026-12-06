package org.sugar.media.sipserver.strategy.signal;

import cn.hutool.core.lang.Console;
import gov.nist.javax.sip.RequestEventExt;
import gov.nist.javax.sip.message.SIPRequest;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;
import org.sugar.media.beans.gb.SdpInfo;
import org.sugar.media.service.gb.ChannelService;
import org.sugar.media.sipserver.SipServer;
import org.sugar.media.sipserver.manager.SipCacheService;
import org.sugar.media.sipserver.manager.SsrcManager;
import org.sugar.media.sipserver.sender.SipRequestSender;
import org.sugar.media.sipserver.sender.SipSenderService;
import org.sugar.media.sipserver.utils.SipUtils;

import javax.sip.ServerTransaction;
import javax.sip.address.SipURI;
import javax.sip.address.URI;
import javax.sip.message.Response;

import java.nio.charset.StandardCharsets;

import static cn.dev33.satoken.SaManager.log;


/**
 * invite 命令，media作为nvr时调用，把对应的流通过rtp方式推送到sip返回的地址
 */
@Component
@SipSignal("INVITE")
public class InviteEventService implements SipSignalHandler {


    @Resource
    private SipSenderService sipSenderService;

    @Resource
    private SipUtils sipUtils;

    @Resource
    private SipRequestSender sipRequestSender;

    @Resource
    private SsrcManager ssrcManager;

    @Resource
    private SipCacheService sipCacheService;

    @Resource
    private ChannelService channelService;


    @Override
    public void processMessage(RequestEventExt evtExt) {

        try {
            SIPRequest request = (SIPRequest) evtExt.getRequest();

            // 1. 解析 INVITE SDP
            String sdp = new String(
                    request.getRawContent(),
                    StandardCharsets.UTF_8
            );

            Console.log("收到 INVITE SDP:\n{}", sdp);

            // 2. 解析对方 SDP
            // c=IN IP4 192.168.110.249
            // m=video 10000 RTP/AVP ...
            // y=0200005144

            SdpInfo sdpInfo = this.parseSdp(sdp);
            Console.log(sdpInfo);


            // 3. 根据 Subject / SDP / Request-URI 找到对应通道
            // Channel channel = ...


            URI requestURI = request.getRequestURI();

            String deviceId = null;

            if (requestURI instanceof SipURI sipURI) {
                deviceId = sipURI.getUser();
            }

            log.info("INVITE DeviceID={}", deviceId);

            // 4. 分配 SSRC
            // SsrcInfoBean ssrcInfo = ssrcManager...

            // 5. 启动 RTP 推流
            // channelService...
            // ZLM / RTP 推流...

            // 6. RTP 推流准备好以后回复 200 OK
            ServerTransaction transaction =
                    evtExt.getServerTransaction();

            if (transaction == null) {
                transaction = SipServer.udpSipProvider()
                        .getNewServerTransaction(request);
            }

            Response response =
                    SipServer.getSipFactory()
                            .createMessageFactory()
                            .createResponse(Response.OK, request);

            // 这里加入你的 200 OK SDP
//            String responseSdp = buildResponseSdp(...);
//
//            ContentTypeHeader contentType =
//                    SipServer.getSipFactory()
//                            .createHeaderFactory()
//                            .createContentTypeHeader(
//                                    "APPLICATION",
//                                    "SDP"
//                            );
//
//            response.setContent(
//                    responseSdp.getBytes(StandardCharsets.UTF_8),
//                    contentType
//            );
//
//            transaction.sendResponse(response);

        } catch (Exception e) {
            log.error("处理 INVITE失败", e);
        }
    }

    public SdpInfo parseSdp(String sdp) {

        SdpInfo info = new SdpInfo();

        String[] lines = sdp.split("\\r?\\n");

        for (String line : lines) {

            line = line.trim();

            if (line.isEmpty()) {
                continue;
            }

            // c=IN IP4 192.168.110.249
            if (line.startsWith("c=")) {

                String[] parts = line.substring(2).trim().split("\\s+");

                if (parts.length >= 3) {
                    info.setIp(parts[2]);
                }

                continue;
            }

            // m=video 10000 RTP/AVP 96 97 98 99
            if (line.startsWith("m=")) {

                String[] parts = line.substring(2).trim().split("\\s+");

                if (parts.length >= 4) {

                    info.setMedia(parts[0]);

                    info.setPort(Integer.parseInt(parts[1]));

                    for (int i = 3; i < parts.length; i++) {
                        info.getPayloadTypes()
                                .add(Integer.parseInt(parts[i]));
                    }
                }

                continue;
            }

            // y=0200005144
            if (line.startsWith("y=")) {

                info.setSsrc(
                        line.substring(2).trim()
                );

                continue;
            }

            // a=recvonly
            if ("a=recvonly".equalsIgnoreCase(line)) {

                info.setRecvOnly(true);

                continue;
            }

            // a=sendonly
            if ("a=sendonly".equalsIgnoreCase(line)) {

                info.setSendOnly(true);

                continue;
            }

            // u=10000000001321111111:0
            if (line.startsWith("u=")) {

                info.setSessionUri(
                        line.substring(2).trim()
                );

                continue;
            }

            // o=44020000002000000001 0 0 IN IP4 192.168.110.249
            if (line.startsWith("o=")) {

                String[] parts =
                        line.substring(2).trim().split("\\s+");

                if (parts.length > 0) {
                    info.setOriginUsername(parts[0]);
                }
            }
        }

        return info;
    }
}
