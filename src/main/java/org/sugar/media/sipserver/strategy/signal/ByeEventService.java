package org.sugar.media.sipserver.strategy.signal;

import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import gov.nist.javax.sip.RequestEventExt;
import gov.nist.javax.sip.message.SIPRequest;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.sugar.media.beans.gb.GbCascadePlaySession;
import org.sugar.media.beans.gb.SsrcInfoBean;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.model.node.NodeModel;
import org.sugar.media.repository.gb.GbPlatformRepo;
import org.sugar.media.service.gb.ChannelService;
import org.sugar.media.service.media.ZlmApiService;
import org.sugar.media.service.node.NodeService;
import org.sugar.media.sipserver.manager.GbCascadePlayManager;
import org.sugar.media.sipserver.manager.SipCacheService;
import org.sugar.media.sipserver.manager.SsrcManager;
import org.sugar.media.sipserver.sender.SipSenderService;
import org.sugar.media.sipserver.utils.SipLogRecorder;
import org.sugar.media.sipserver.utils.SipUtils;

import javax.sip.header.CallIdHeader;
import java.util.Optional;

/**
 * BYE 处理，按来源分两类：
 * <ol>
 *   <li>上级平台结束点播：按 Call-ID 找到级联推流会话（GbCascadePlaySession），
 *       用其中记录的节点/app/stream/ssrc 调 ZLM stopSendRtp，移除会话并回 200 OK；
 *       同时以平台维度写 gb_sip_log，与 INVITE 的日志通过 Call-ID 对应；</li>
 *   <li>国标摄像头结束推流：沿用原有逻辑，按 From.user 找到点播 SSRC 并释放。</li>
 * </ol>
 *
 * <p>判断顺序很重要：级联会话优先。若上级 BYE 的 Call-ID 恰好和某个摄像头点流会话重合，
 * 必须先走级联分支，否则会误释放摄像头 SSRC 而漏停上级的 RTP 转发。</p>
 */
@Slf4j
@Component
@SipSignal("BYE")
public class ByeEventService implements SipSignalHandler {

    @Resource
    private SipSenderService sipSenderService;

    @Resource
    private SipUtils sipUtils;

    @Resource
    private SsrcManager ssrcManager;

    @Resource
    private SipCacheService sipCacheService;

    @Resource
    private ChannelService channelService;

    @Resource
    private GbCascadePlayManager gbCascadePlayManager;

    @Resource
    private ZlmApiService zlmApiService;

    @Resource
    private NodeService nodeService;

    @Resource
    private GbPlatformRepo gbPlatformRepo;

    @Resource
    private SipLogRecorder sipLogRecorder;

    @Override
    public void processMessage(RequestEventExt evtExt) {
        SIPRequest sipRequest = (SIPRequest) evtExt.getRequest();
        CallIdHeader callIdHeader = (CallIdHeader) sipRequest.getHeader(CallIdHeader.NAME);
        String callId = callIdHeader == null ? null : callIdHeader.getCallId();
        String remoteIp = sipRequest.getRemoteAddress() == null ? null : sipRequest.getRemoteAddress().getHostAddress();
        Integer remotePort = sipRequest.getRemotePort();

        // 完整入参日志：BYE 必须能用 Call-ID 对应到前面的 INVITE
        log.info("[级联点播] <<< 收到 BYE: callId={}, remote={}:{}, requestURI={}, sipMessage={}",
                callId, remoteIp, remotePort, sipRequest.getRequestURI(), sipRequest.toString());
        try {
            // 1. 优先按 Call-ID 匹配级联点播会话（上级平台结束点播）
            GbCascadePlaySession cascade = gbCascadePlayManager.get(callId);
            if (cascade != null) {
                log.info("[级联点播] BYE 命中级联会话: callId={}, tenantId={}, platformDbId={}, platformName={}, "
                                + "platformCode={}, channelCode={}, app={}, stream={}, ssrc={}, nodeId={}, dst={}:{}",
                        callId, cascade.getTenantId(), cascade.getPlatformDbId(), cascade.getPlatformName(),
                        cascade.getPlatformId(), cascade.getChannelCode(), cascade.getApp(), cascade.getStream(),
                        cascade.getSsrc(), cascade.getNodeId(), cascade.getDstIp(), cascade.getDstPort());
                stopCascadePush(cascade);
                gbCascadePlayManager.remove(callId);
                sipSenderService.sendByeOkMsg(evtExt);
                recordPlatformBye(cascade, remoteIp, remotePort);
                log.info("[级联点播] 上级 BYE 处理完成，RTP 转发已停止: callId={}, channelCode={}",
                        callId, cascade.getChannelCode());
                return;
            }

            // 2. 未命中级联会话，按国标摄像头 BYE 处理（沿用原有逻辑）
            log.debug("[级联点播] BYE 未命中级联会话，转摄像头 BYE 逻辑: callId={}", callId);
            String deviceId = this.sipUtils.getDeviceId(sipRequest);
            SsrcInfoBean invite = this.ssrcManager.getSsrcByCode(deviceId);
            if (ObjectUtil.isEmpty(invite)) {
                log.debug("[级联点播] 摄像头 BYE 未找到对应点流会话，忽略: callId={}, deviceId={}", callId, deviceId);
                return;
            }
            log.info("[级联点播] 收到摄像头 BYE，释放点流 SSRC: callId={}, deviceId={}, ssrc={}, channelCode={}",
                    callId, deviceId, invite.getSsrc(), invite.getChannelCode());
            this.sipSenderService.sendByeOkMsg(evtExt);
            this.ssrcManager.releaseSsrc(invite.getSsrc(), invite.getChannelCode());

        } catch (Exception e) {
            log.error("[级联点播] 处理 BYE 失败: callId={}", callId, e);
        }
    }

    /**
     * 以平台维度补记一条 BYE 日志，使 gb_sip_log 里同一个 Call-ID 能同时看到
     * 「收到点播请求 / 推流成功 / 上级结束点播」完整过程。
     * 平台配置已被删除时静默跳过，不影响 BYE 200 OK 的发送。
     */
    private void recordPlatformBye(GbCascadePlaySession session, String remoteIp, Integer remotePort) {
        if (session.getPlatformDbId() == null) {
            return;
        }
        GbPlatformModel platform = gbPlatformRepo.findById(session.getPlatformDbId()).orElse(null);
        if (platform == null) {
            return;
        }
        sipLogRecorder.platform(platform, "IN", "BYE", "上级结束点播", "200", "SUCCESS",
                StrUtil.format("callId={}, platformCode={}, channelCode={}, tenantId={}, "
                                + "app={}, stream={}, ssrc={}, nodeId={}, dst={}:{}, remote={}:{}",
                        session.getCallId(), session.getPlatformId(), session.getChannelCode(),
                        session.getTenantId(), session.getApp(), session.getStream(), session.getSsrc(),
                        session.getNodeId(), session.getDstIp(), session.getDstPort(), remoteIp, remotePort),
                session.getCallId());
    }

    /**
     * 停止级联点播的 RTP 转发。
     * app/stream/ssrc/nodeId 全部来自 INVITE 时登记的会话，必须与 startSendRtp 完全一致，
     * 否则 ZLM 找不到对应的发送通道，会出现「上级已 BYE 但 RTP 仍在推」的泄漏。
     */
    private void stopCascadePush(GbCascadePlaySession session) {
        try {
            Optional<NodeModel> nodeOpt = nodeService.getNode(session.getNodeId());
            if (nodeOpt.isEmpty()) {
                log.warn("[级联点播] 停止推流时节点不存在: callId={}, nodeId={}, app={}, stream={}, ssrc={}",
                        session.getCallId(), session.getNodeId(), session.getApp(), session.getStream(), session.getSsrc());
                return;
            }
            log.info("[级联点播] 准备 stopSendRtp: callId={}, nodeId={}, vhost=__defaultVhost__, app={}, stream={}, ssrc={}",
                    session.getCallId(), session.getNodeId(), session.getApp(), session.getStream(), session.getSsrc());
            zlmApiService.stopSendRtp(
                    nodeOpt.get(),
                    "__defaultVhost__",
                    session.getApp(),
                    session.getStream(),
                    session.getSsrc()
            );
            log.info("[级联点播] stopSendRtp 已调用: callId={}, {}/{} ssrc={}",
                    session.getCallId(), session.getApp(), session.getStream(), session.getSsrc());
        } catch (Exception e) {
            log.error("[级联点播] 停止 RTP 推流失败: callId={}", session.getCallId(), e);
        }
    }
}
