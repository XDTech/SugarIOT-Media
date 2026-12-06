package org.sugar.media.sipserver.strategy.signal;

import cn.hutool.core.util.StrUtil;
import gov.nist.javax.sip.RequestEventExt;
import gov.nist.javax.sip.message.SIPRequest;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.sugar.media.beans.gb.GbCascadePlaySession;
import org.sugar.media.beans.gb.SdpInfo;
import org.sugar.media.service.gb.GbCascadePlayService;
import org.sugar.media.sipserver.SipServer;
import org.sugar.media.sipserver.manager.GbCascadePlayManager;
import org.sugar.media.sipserver.utils.SipConfUtils;
import org.sugar.media.sipserver.utils.SipLogRecorder;
import org.sugar.media.sipserver.utils.SipUtils;

import javax.sip.ServerTransaction;
import javax.sip.address.SipURI;
import javax.sip.address.URI;
import javax.sip.header.CallIdHeader;
import javax.sip.header.ContentTypeHeader;
import javax.sip.header.FromHeader;
import javax.sip.message.Request;
import javax.sip.message.Response;
import java.nio.charset.StandardCharsets;

/**
 * INVITE 处理：上级平台点播本平台共享出来的通道（本平台作为 GB28181 下级媒体服务器）。
 *
 * <p>处理步骤：</p>
 * <ol>
 *   <li>解析 SDP，拿到上级的收流地址（c=/m=）、期望 SSRC（y=）和通道编号（u=）；</li>
 *   <li>把 Call-ID / From.user / Request-URI / 来源 IP:端口 / 完整 SIP 报文与 SDP 原文
 *       全部打印到应用日志，便于按 Call-ID 溯源；</li>
 *   <li>交给 {@link GbCascadePlayService} 完成平台定位、共享记录匹配、来源解析、
 *       流准备与 PS-RTP 推流；该服务同时以平台维度写 gb_sip_log；</li>
 *   <li>推流成功后用同一个 ServerTransaction 回带 SDP 的 200 OK（a=sendonly），
 *       失败回 400 / 486，并补记发出的响应日志。</li>
 * </ol>
 *
 * <p>必须用同一个 ServerTransaction 发响应，否则上级的 ACK 无法与本次 INVITE 匹配。
 * BYE 时由 {@link ByeEventService} 按 Call-ID 找到会话并调用 stopSendRtp。</p>
 *
 * <p>注意：这里只做 SIP 解析与信令应答，不碰业务库和 ZLM，避免事务/资源交叉。</p>
 */
@Slf4j
@Component
@SipSignal("INVITE")
public class InviteEventService implements SipSignalHandler {

    @Resource
    private SipUtils sipUtils;

    @Resource
    private SipConfUtils sipConfUtils;

    @Resource
    private GbCascadePlayService gbCascadePlayService;

    @Resource
    private GbCascadePlayManager gbCascadePlayManager;

    @Resource
    private SipLogRecorder sipLogRecorder;

    @Override
    public void processMessage(RequestEventExt evtExt) {
        try {
            SIPRequest request = (SIPRequest) evtExt.getRequest();
            String callId = extractCallId(request);
            String remoteIp = request.getRemoteAddress() == null ? null : request.getRemoteAddress().getHostAddress();
            Integer remotePort = request.getRemotePort();

            // 1. 完整入参日志：SIP 报文全文 + Request-URI + 来源地址。
            //    GB28181 排障时最常缺的就是「谁在什么时候点了哪个编号」，
            //    callId 是贯穿 INVITE / 200 OK / BYE / gb_sip_log 的唯一线索。
            log.info("[级联点播] <<< 收到 INVITE: callId={}, remote={}:{}, requestURI={}, sipMessage={}",
                    callId, remoteIp, remotePort, request.getRequestURI(), request.toString());

            // 2. 解析 SDP：上级收流地址、端口、SSRC 与 u= 通道信息全部记录原文与解析结果
            String sdp = request.getRawContent() == null ? null
                    : new String(request.getRawContent(), StandardCharsets.UTF_8);
            log.info("[级联点播] INVITE SDP 原文: callId={}, sdp={}", callId, sdp);
            SdpInfo sdpInfo = this.parseSdp(sdp);
            log.info("[级联点播] SDP 解析结果: callId={}, ip={}, port={}, ssrc={}, media={}, "
                            + "sessionUri={}, originUsername={}, recvOnly={}, sendOnly={}, payloads={}",
                    callId, sdpInfo.getIp(), sdpInfo.getPort(), sdpInfo.getSsrc(), sdpInfo.getMedia(),
                    sdpInfo.getSessionUri(), sdpInfo.getOriginUsername(),
                    sdpInfo.isRecvOnly(), sdpInfo.isSendOnly(), sdpInfo.getPayloadTypes());

            // 3. 关键字段提取：
            //    通道编码优先取 SDP u=（如 10000000001320000011:0），退回 Request-URI user；
            //    上级平台编号取 From.user（不是本平台数据库主键）。
            String channelCode = extractChannelCode(sdpInfo, request);
            String platformCode = extractPlatformId(request);
            log.info("[级联点播] 关键字段: callId={}, platformCode={}, channelCode={}, remote={}:{}",
                    callId, platformCode, channelCode, remoteIp, remotePort);

            // 4. 拿 ServerTransaction（响应必须通过同一个事务发送，ACK 才能正确匹配）
            ServerTransaction transaction = evtExt.getServerTransaction();
            if (transaction == null) {
                transaction = SipServer.udpSipProvider().getNewServerTransaction(request);
            }

            // 5. 参数校验：缺任意一项都无法准备 RTP 推送，回 400 并记录原因
            if (StrUtil.isBlank(channelCode) || StrUtil.isBlank(platformCode)
                    || StrUtil.isBlank(sdpInfo.getIp())
                    || sdpInfo.getPort() <= 0 || StrUtil.isBlank(sdpInfo.getSsrc())) {
                log.warn("[级联点播] INVITE 信息不完整，回 400: callId={}, platformCode={}, channelCode={}, sdp={}",
                        callId, platformCode, channelCode, sdpInfo);
                sendResponse(transaction, request, Response.BAD_REQUEST, null);
                sipLogRecorder.outgoingResponse(request, Response.BAD_REQUEST, "点播失败：INVITE 参数不完整");
                return;
            }

            // 6. 准备流 + 启动 RTP 转发（服务内部会写平台维度详细日志）
            GbCascadePlaySession session = gbCascadePlayService.play(
                    callId, channelCode, platformCode, remoteIp, remotePort, sdpInfo);

            if (session == null) {
                log.warn("[级联点播] 点播失败，回 486: callId={}, platformCode={}, channelCode={}, remote={}:{}",
                        callId, platformCode, channelCode, remoteIp, remotePort);
                sendResponse(transaction, request, Response.BUSY_HERE, null);
                sipLogRecorder.outgoingResponse(request, Response.BUSY_HERE, "点播失败：无可用流或推流失败");
                return;
            }

            // 7. 回复带 SDP 的 200 OK（本平台发流，a=sendonly）
            String responseSdp = buildResponseSdp(session);
            sendResponse(transaction, request, Response.OK, responseSdp);
            sipLogRecorder.outgoingResponse(request, Response.OK, "点播成功 200 OK (RTP 转发)");
            log.info("[级联点播] 200 OK 已发送: callId={}, channelCode={}, platformCode={}, "
                            + "localPort={}, ssrc={}, responseSdp={}",
                    callId, channelCode, platformCode, session.getLocalPort(), session.getSsrc(), responseSdp);

        } catch (Exception e) {
            log.error("[级联点播] 处理 INVITE 失败", e);
        }
    }

    /**
     * 提取上级点播的「共享通道编号」。
     *
     * <p>标准 GB28181 INVITE 的 u= 形如 {@code 10000000001320000011:0}，
     * 冒号前是通道编号，冒号后是流序号；部分上级不写 u=，此时退回 Request-URI 的 user 部分。
     * 这个编号是上级在目录里看到的共享编号，不是本地 DeviceChannelModel 的原始编号。</p>
     */
    private String extractChannelCode(SdpInfo sdpInfo, SIPRequest request) {
        String code = sdpInfo.getSessionUri();
        if (StrUtil.isNotBlank(code)) {
            // u=10000000001320000011:0 -> 取冒号前的通道编码
            int idx = code.indexOf(':');
            code = idx > 0 ? code.substring(0, idx) : code;
            return code.trim();
        }
        URI requestURI = request.getRequestURI();
        if (requestURI instanceof SipURI sipURI) {
            return sipURI.getUser();
        }
        return null;
    }

    /**
     * 提取上级平台国标编号：取 From 头 user。
     *
     * <p>注意这不是 gb_platform 表的主键，而是「对方 28181 平台 ID」字段。
     * 多租户可能配置多条相同编号的上级平台记录，真正的租户归属由共享编号决定，
     * 参见 GbCascadePlayService.resolvePlatforms()。</p>
     */
    private String extractPlatformId(SIPRequest request) {
        FromHeader fromHeader = (FromHeader) request.getHeader(FromHeader.NAME);
        if (fromHeader == null || fromHeader.getAddress() == null || fromHeader.getAddress().getURI() == null) {
            return null;
        }
        URI uri = fromHeader.getAddress().getURI();
        if (uri instanceof SipURI sipURI) {
            return sipURI.getUser();
        }
        return uri.toString();
    }

    /**
     * 提取 SIP Call-ID：日志溯源与 BYE 停流的主键。
     * 会话以 Call-ID 注册到 GbCascadePlayManager，BYE 必须能匹配到同一条。
     */
    private String extractCallId(SIPRequest request) {
        CallIdHeader callIdHeader = (CallIdHeader) request.getHeader(CallIdHeader.NAME);
        return callIdHeader == null ? null : callIdHeader.getCallId();
    }

    /**
     * 构造 200 OK 的 SDP：本平台作为媒体流发送者，因此是 a=sendonly。
     *
     * <p>c=/m= 用本平台 SIP 出口 IP（公网优先）和 ZLM startSendRtp 返回的本地端口；
     * y= 必须回显上级 INVITE 中的 SSRC，上级才认得这一路 RTP。
     * 端口优先用 startSendRtp 的实际端口，取不到时退回 SIP 配置端口。</p>
     */
    private String buildResponseSdp(GbCascadePlaySession session) {
        String localIp = StrUtil.blankToDefault(sipConfUtils.getRemoteIp(), sipConfUtils.getIp());
        int port = session.getLocalPort() != null && session.getLocalPort() > 0
                ? session.getLocalPort() : sipConfUtils.getPort();
        return StrUtil.format("""
                v=0
                o={} 0 0 IN IP4 {}
                s=Play
                c=IN IP4 {}
                t=0 0
                m=video {} RTP/AVP 96
                a=sendonly
                a=rtpmap:96 PS/90000
                y={}
                """, sipConfUtils.getId(), localIp, localIp, port, session.getSsrc());
    }

    /**
     * 通过同一个 ServerTransaction 发送 SIP 响应（可选带 SDP body）。
     * 事务一致是 ACK 能正确匹配的前提；这里统一捕获发送异常并记录，
     * 避免因为 SIP 栈异常把点播线程打断。
     */
    private void sendResponse(ServerTransaction transaction, SIPRequest request, int status, String sdp) {
        try {
            Response response = SipServer.getSipFactory()
                    .createMessageFactory()
                    .createResponse(status, request);
            if (StrUtil.isNotBlank(sdp)) {
                ContentTypeHeader contentType = SipServer.getSipFactory()
                        .createHeaderFactory()
                        .createContentTypeHeader("APPLICATION", "SDP");
                response.setContent(sdp.getBytes(StandardCharsets.UTF_8), contentType);
            }
            transaction.sendResponse(response);
        } catch (Exception e) {
            log.error("[级联点播] 发送 SIP 响应失败: status={}", status, e);
        }
    }

    /**
     * 解析上级 INVITE 的 SDP，只取点播推流真正需要的字段：
     * c= / m= 上级收流地址与端口、y= 期望 SSRC、u= 通道编号、a=recvonly/sendonly 方向、o= 来源标识。
     * payloadTypes 只做记录，本平台按 GB28181 约定固定用 96（PS）推流。
     */
    public SdpInfo parseSdp(String sdp) {
        SdpInfo info = new SdpInfo();
        if (StrUtil.isBlank(sdp)) {
            log.warn("[级联点播] SDP 为空，返回空解析结果");
            return info;
        }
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
                        info.getPayloadTypes().add(Integer.parseInt(parts[i]));
                    }
                }
                continue;
            }
            // y=0200004899
            if (line.startsWith("y=")) {
                info.setSsrc(line.substring(2).trim());
                continue;
            }
            if ("a=recvonly".equalsIgnoreCase(line)) {
                info.setRecvOnly(true);
                continue;
            }
            if ("a=sendonly".equalsIgnoreCase(line)) {
                info.setSendOnly(true);
                continue;
            }
            // u=10000000001320000011:0
            if (line.startsWith("u=")) {
                info.setSessionUri(line.substring(2).trim());
                continue;
            }
            // o=44020000002000000001 0 0 IN IP4 192.168.110.249
            if (line.startsWith("o=")) {
                String[] parts = line.substring(2).trim().split("\\s+");
                if (parts.length > 0) {
                    info.setOriginUsername(parts[0]);
                }
            }
        }
        return info;
    }
}
