package org.sugar.media.service.gb;

import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.sugar.media.beans.gb.GbCascadePlaySession;
import org.sugar.media.beans.gb.GbChannelSourceInfo;
import org.sugar.media.beans.gb.SdpInfo;
import org.sugar.media.beans.gb.SsrcInfoBean;
import org.sugar.media.beans.hooks.zlm.StartSendRtpBean;
import org.sugar.media.beans.hooks.zlm.StreamInfoBean;
import org.sugar.media.enums.GbChannelSourceTypeEnum;
import org.sugar.media.enums.GbPushStatusEnum;
import org.sugar.media.enums.StatusEnum;
import org.sugar.media.model.gb.DeviceChannelModel;
import org.sugar.media.model.gb.DeviceModel;
import org.sugar.media.model.gb.GbPlatformChannelModel;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.model.node.NodeModel;
import org.sugar.media.model.stream.StreamPullModel;
import org.sugar.media.repository.gb.ChannelRepo;
import org.sugar.media.repository.gb.DeviceRepo;
import org.sugar.media.repository.gb.GbPlatformChannelRepo;
import org.sugar.media.repository.gb.GbPlatformRepo;
import org.sugar.media.repository.stream.StreamPullRepo;
import org.sugar.media.service.LoadBalanceService;
import org.sugar.media.service.media.ZlmApiService;
import org.sugar.media.service.node.NodeService;
import org.sugar.media.service.stream.StreamPullService;
import org.sugar.media.sipserver.manager.GbCascadePlayManager;
import org.sugar.media.sipserver.manager.SsrcManager;
import org.sugar.media.sipserver.utils.SipLogRecorder;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 级联点播推流服务（本平台作为下级，向上级平台提供媒体流）。
 *
 * <p>完整链路：</p>
 * <ol>
 *   <li>上级发 INVITE，携带目标通道的共享编号（SDP u= 或 Request-URI user）、
 *       上级收流地址（c= / m=）以及期望 SSRC（y=）；</li>
 *   <li>本服务按「上级平台国标编号 + 来源地址」缩小候选平台范围，再用共享编号收敛到
 *       唯一一条共享记录 —— 因为多租户可能同时级联同一个上级平台，
 *       单靠编号/IP/端口无法定位租户，最终依据是共享记录本身；</li>
 *   <li>按共享记录的 sourceType + sourceId 解析真实来源（GB / PROXY / LIVE），
 *       拿到 ZLM 上的 app/stream/nodeId；</li>
 *   <li>确保本平台 ZLM 上存在该流：
 *       GB 国标流可能因「无人观看自动断开」被关闭，此时复用 channelService.inviteChannel
 *       重新向摄像头发 INVITE 点流，并轮询等待 rtp/{deviceId}_{channelCode} 就绪；
 *       PROXY 重新拉起拉流代理；LIVE 等待推流端推流；</li>
 *   <li>调用 ZLM startSendRtp，以 PS-RTP（pt=96, use_ps=1, UDP）把流推到上级 SDP 指定地址；</li>
 *   <li>登记 GbCascadePlaySession，BYE 时按 Call-ID 找到会话并 stopSendRtp。</li>
 * </ol>
 *
 * <p>日志约定：所有入参、候选、命中记录、流标识、RTP 参数与结果都会打印应用日志，
 * 同时以平台维度写入 gb_sip_log（SIP 日志表），可在「运行详情 - 日志」按 Call-ID 溯源。</p>
 *
 * 本服务只负责「准备流 + 启停 RTP 转发」，SIP 信令的响应由 InviteEventService 发送。
 */
@Slf4j
@Service
public class GbCascadePlayService {

    @Resource
    private GbPlatformChannelRepo gbPlatformChannelRepo;
    @Resource
    private GbPlatformRepo gbPlatformRepo;
    @Resource
    private GbChannelSourceService gbChannelSourceService;
    @Resource
    private ChannelRepo channelRepo;
    @Resource
    private DeviceRepo deviceRepo;
    @Resource
    private StreamPullRepo streamPullRepo;
    @Resource
    private ChannelService channelService;
    @Resource
    private NodeService nodeService;
    @Resource
    private ZlmApiService zlmApiService;
    @Resource
    private StreamPullService streamPullService;
    @Resource
    private LoadBalanceService loadBalanceService;
    @Resource
    private SsrcManager ssrcManager;
    @Resource
    private GbCascadePlayManager gbCascadePlayManager;
    @Resource
    private SipLogRecorder sipLogRecorder;

    /** 等待国标流就绪的最大次数与间隔（约 10 秒） */
    private static final int WAIT_STREAM_TIMES = 20;
    private static final long WAIT_STREAM_INTERVAL_MS = 500;

    /**
     * 记录一条平台维度的级联点播日志到 gb_sip_log。
     *
     * <p>detail 中保存完整入参与中间决策（候选平台、命中共享记录、来源、RTP 目标），
     * 便于在「上级平台管理 → 运行详情 → 日志」按 Call-ID 一键溯源。
     * SipLogRecorder 内部有异常兜底，日志失败不会阻断 SIP 处理。</p>
     */
    private void platformLog(GbPlatformModel platform, String callId, String event,
                             String result, String detail) {
        sipLogRecorder.platform(platform, "IN", "INVITE", event, null, result, detail, callId);
    }

    /**
     * 处理上级 INVITE：准备流并把流 RTP 转发给上级平台。
     *
     * <p>参数全部来自 InviteEventService 对 SIP 报文的解析：</p>
     * <ul>
     *   <li>callId：SIP Call-ID，贯穿 INVITE / 200 OK / BYE，是日志溯源主键；</li>
     *   <li>channelCode：上级点播的共享编号；</li>
     *   <li>platformCode：From.user 中的上级平台国标编号，注意不是数据库主键；</li>
     *   <li>remoteIp/remotePort：UDP 包实际来源，用来过滤明显不匹配的上级平台配置，
     *       但多租户级联同一上级时三者可能完全相同，不能作为唯一定位依据；</li>
     *   <li>sdpInfo：上级的收流 IP/端口、期望 SSRC（y=）与 u=/o= 等 SDP 字段。</li>
     * </ul>
     *
     * @return 成功返回会话（供 BYE 停流），失败返回 null（由调用方回 486）
     */
    public GbCascadePlaySession play(String callId, String channelCode, String platformCode,
                                     String remoteIp, Integer remotePort, SdpInfo sdpInfo) {
        // 详细入参日志：后续每一步都可以用 callId 串起来
        log.info("[级联点播] >>> INVITE 入参: callId={}, platformCode={}, channelCode={}, remote={}:{}, sdp={}",
                callId, platformCode, channelCode, remoteIp, remotePort,
                sdpInfo == null ? "null" : StrUtil.format(
                        "ip={}, port={}, ssrc={}, media={}, u={}, o={}, recvOnly={}, sendOnly={}, payloads={}",
                        sdpInfo.getIp(), sdpInfo.getPort(), sdpInfo.getSsrc(), sdpInfo.getMedia(),
                        sdpInfo.getSessionUri(), sdpInfo.getOriginUsername(),
                        sdpInfo.isRecvOnly(), sdpInfo.isSendOnly(), sdpInfo.getPayloadTypes()));
        if (StrUtil.isBlank(channelCode) || StrUtil.isBlank(platformCode) || sdpInfo == null) {
            log.warn("[级联点播] 参数不完整，拒绝点播: callId={}, platformCode={}, channelCode={}, sdpIsNull={}",
                    callId, platformCode, channelCode, sdpInfo == null);
            return null;
        }

        // 1. 按 From 头平台编号 + 来源地址缩小候选平台范围。
        //    多租户可能同时向同一个上级平台级联，编号/IP/端口完全相同，
        //    因此这里允许有多条候选，不再强行取一条；IP/端口只做过滤，
        //    匹配不到时保留全部候选，避免 NAT/端口映射场景下误杀。
        List<GbPlatformModel> platforms = resolvePlatforms(platformCode, remoteIp, remotePort);
        log.info("[级联点播] 候选上级平台: callId={}, count={}, candidates={}",
                callId, platforms.size(),
                platforms.stream().map(p -> StrUtil.format(
                        "id={}/tenant={}/name={}/platformId={}/server={}:{}/domain={}",
                        p.getId(), p.getTenantId(), p.getName(), p.getPlatformId(),
                        p.getServerIp(), p.getServerPort(), p.getDomain())).toList());
        if (platforms.isEmpty()) {
            log.warn("[级联点播] 未找到启用的上级平台配置: callId={}, platformCode={}, remote={}:{}",
                    callId, platformCode, remoteIp, remotePort);
            return null;
        }

        // 2. 在候选租户/平台下用共享编号收敛。
        //    同一上级平台下共享编号必须唯一（共享入口已做跨租户唯一校验）；
        //    这里命中多条说明存在历史脏数据，宁可拒绝也不随机选一条。
        List<GbPlatformChannelModel> matches = new ArrayList<>();
        List<GbPlatformModel> matchedPlatforms = new ArrayList<>();
        for (GbPlatformModel p : platforms) {
            gbPlatformChannelRepo
                    .findByTenantIdAndPlatformIdAndChannelCodeAndEnabledTrue(
                            p.getTenantId(), p.getId(), channelCode)
                    .filter(s -> s.getPushStatus() != GbPushStatusEnum.DELETING)
                    .ifPresent(s -> {
                        matches.add(s);
                        matchedPlatforms.add(p);
                    });
        }
        log.info("[级联点播] 共享编号匹配结果: callId={}, channelCode={}, matchedCount={}",
                callId, channelCode, matches.size());
        if (matches.isEmpty()) {
            log.warn("[级联点播] 候选平台下未找到启用的共享通道: callId={}, platformCode={}, channelCode={}, candidates={}",
                    callId, platformCode, channelCode,
                    platforms.stream()
                            .map(p -> StrUtil.format("id={}/tenant={}", p.getId(), p.getTenantId()))
                            .toList());
            return null;
        }
        if (matches.size() > 1) {
            String conflictDetail = StrUtil.format(
                    "platformCode={}, channelCode={}, matches={}", platformCode, channelCode,
                    matches.stream().map(s -> StrUtil.format("tenant={}/platform={}/share={}",
                            s.getTenantId(), s.getPlatformId(), s.getId())).toList());
            log.warn("[级联点播] 共享编号在多个租户/平台下重复，拒绝点播: callId={}, {}", callId, conflictDetail);
            platformLog(platforms.get(0), callId, "共享编号冲突，拒绝点播", "FAIL", conflictDetail);
            return null;
        }
        GbPlatformChannelModel share = matches.get(0);
        GbPlatformModel platform = matchedPlatforms.get(0);
        log.info("[级联点播] 命中共享记录: callId={}, shareId={}, tenantId={}, platformId={}, platformName={}, "
                        + "channelCode={}, channelName={}, sourceType={}, sourceId={}, enabled={}, pushStatus={}",
                callId, share.getId(), share.getTenantId(), share.getPlatformId(), platform.getName(),
                share.getChannelCode(), share.getChannelName(), share.getSourceType(), share.getSourceId(),
                share.getEnabled(), share.getPushStatus());
        platformLog(platform, callId, "收到上级点播请求", "INFO",
                StrUtil.format("platformCode={}, remote={}:{}, channelCode={}, sdpIp={}, rtpPort={}, y={}, u={}",
                        platformCode, remoteIp, remotePort, channelCode,
                        sdpInfo.getIp(), sdpInfo.getPort(), sdpInfo.getSsrc(), sdpInfo.getSessionUri()));

        GbChannelSourceTypeEnum sourceType = share.getSourceType();
        Long sourceId = share.getSourceId();
        Long tenantId = share.getTenantId();

        // 3. 解析来源流：sourceType + sourceId 是共享关系的业务主键，
        //    统一解析成 app/stream/nodeId 后才能真正找到 ZLM 上的媒体流。
        Optional<GbChannelSourceInfo> sourceOpt = gbChannelSourceService.getChannel(sourceType, sourceId, tenantId);
        if (sourceOpt.isEmpty()) {
            String reason = StrUtil.format("sourceType={}, sourceId={}, tenantId={}", sourceType, sourceId, tenantId);
            log.warn("[级联点播] 来源通道不存在或租户不匹配: callId={}, {}", callId, reason);
            platformLog(platform, callId, "点播失败：来源通道不存在", "FAIL", reason);
            return null;
        }
        GbChannelSourceInfo source = sourceOpt.get();
        String app = source.getApp();
        String stream = source.getStream();
        log.info("[级联点播] 来源解析结果: callId={}, sourceType={}, sourceId={}, deviceCode={}, localChannelCode={}, "
                        + "app={}, stream={}, nodeId={}, onlineStatus={}, mediaServer={}",
                callId, sourceType, sourceId, source.getDeviceCode(), source.getChannelCode(),
                app, stream, source.getNodeId(), source.getOnlineStatus(), source.getMediaServer());

        // 4. 确保本平台 ZLM 上存在可转发的流，并拿到流实际所在的节点。
        //    GB 国标流可能因无人观看被 ZLM 关闭，这里会重新向摄像头发 INVITE；
        //    返回的节点是「流实际落地」的节点，后续 startSendRtp 必须在同一节点执行。
        Long streamNodeId = ensureStreamReady(sourceType, sourceId, app, stream, source.getNodeId(), channelCode);
        if (streamNodeId == null) {
            String reason = StrUtil.format("sourceType={}, sourceId={}, app={}, stream={}, configuredNodeId={}",
                    sourceType, sourceId, app, stream, source.getNodeId());
            log.warn("[级联点播] 媒体流未就绪，无法转发: callId={}, {}", callId, reason);
            platformLog(platform, callId, "点播失败：媒体流未就绪", "FAIL", reason);
            return null;
        }

        Optional<NodeModel> nodeOpt = nodeService.getNode(streamNodeId);
        if (nodeOpt.isEmpty()) {
            String reason = StrUtil.format("nodeId={}", streamNodeId);
            log.warn("[级联点播] 媒体节点不存在: callId={}, {}", callId, reason);
            platformLog(platform, callId, "点播失败：媒体节点不存在", "FAIL", reason);
            return null;
        }
        NodeModel node = nodeOpt.get();

        // 5. 启动 PS-RTP 推流到上级平台。
        //    y= 是上级期望的 SSRC，pt=96 对应 PS，use_ps=1 + UDP 是 GB28181 常规组合；
        //    目标地址/端口严格取上级 INVITE 的 c=/m=，不使用本地配置，避免推错目标。
        String ssrc = sdpInfo.getSsrc();
        if (StrUtil.isBlank(ssrc)) {
            log.warn("[级联点播] SDP 未携带 y= SSRC，无法推流: callId={}", callId);
            platformLog(platform, callId, "点播失败：SDP 缺少 y= SSRC", "FAIL", "sdp=" + sdpInfo);
            return null;
        }
        String vhost = StrUtil.blankToDefault(node.getVhost(), "__defaultVhost__");
        log.info("[级联点播] 准备 startSendRtp: callId={}, nodeId={}, nodeName={}, vhost={}, app={}, stream={}, "
                        + "ssrc={}, target={}:{}, isUdp=1, pt=96, usePs=1",
                callId, node.getId(), node.getName(), vhost, app, stream, ssrc,
                sdpInfo.getIp(), sdpInfo.getPort());
        StartSendRtpBean rtp = zlmApiService.startSendRtp(
                node, vhost, app, stream, ssrc,
                sdpInfo.getIp(), sdpInfo.getPort(),
                1,     // isUdp: GB28181 默认 UDP
                null,  // srcPort: 随机
                96,    // pt: PS
                1,     // usePs: PS 封装
                0      // onlyAudio
        );
        if (rtp == null || !Integer.valueOf(0).equals(rtp.getCode())) {
            String failDetail = StrUtil.format(
                    "code={}, msg={}, nodeId={}, {}/{} -> {}:{}, ssrc={}",
                    rtp == null ? null : rtp.getCode(), rtp == null ? null : rtp.getMsg(),
                    node.getId(), app, stream, sdpInfo.getIp(), sdpInfo.getPort(), ssrc);
            log.error("[级联点播] ZLM startSendRtp 失败: callId={}, {}", callId, failDetail);
            platformLog(platform, callId, "点播失败：startSendRtp 失败", "FAIL", failDetail);
            return null;
        }
        log.info("[级联点播] startSendRtp 成功: callId={}, localPort={}, ssrc={}",
                callId, rtp.getLocalPort(), ssrc);

        // 6. 登记会话：BYE 时按 Call-ID 找到它并 stopSendRtp。
        //    会话里冗余 platformDbId/platformName，便于 BYE 阶段也能写平台维度日志。
        GbCascadePlaySession session = new GbCascadePlaySession();
        session.setCallId(callId);
        session.setSsrc(ssrc);
        session.setDstIp(sdpInfo.getIp());
        session.setDstPort(sdpInfo.getPort());
        session.setApp(app);
        session.setStream(stream);
        session.setNodeId(streamNodeId);
        session.setLocalPort(rtp.getLocalPort());
        session.setChannelCode(channelCode);
        session.setSourceType(sourceType == null ? null : sourceType.name());
        session.setSourceId(sourceId);
        session.setTenantId(tenantId);
        session.setPlatformId(platformCode);
        session.setPlatformDbId(platform.getId());
        session.setPlatformName(platform.getName());
        session.setCreatedAt(System.currentTimeMillis());
        gbCascadePlayManager.register(session);

        String successDetail = StrUtil.format(
                "tenantId={}, platformDbId={}, platformCode={}, channelCode={}, shareId={}, "
                        + "sourceType={}, sourceId={}, {}/{}@nodeId={} -> {}:{}, ssrc={}, localPort={}",
                tenantId, platform.getId(), platformCode, channelCode, share.getId(),
                sourceType, sourceId, app, stream, streamNodeId,
                sdpInfo.getIp(), sdpInfo.getPort(), ssrc, rtp.getLocalPort());
        log.info("[级联点播] 推流已建立: callId={}, {}", callId, successDetail);
        platformLog(platform, callId, "点播成功，RTP 已建立", "SUCCESS", successDetail);
        return session;
    }

    /**
     * 按上级平台国标编号 + 来源地址缩小候选平台范围。
     *
     * 多租户可以同时向同一个上级平台发起级联，此时 platformCode/serverIp/serverPort
     * 完全相同，这里**不强行选一条**，而是把候选全部交给调用方用共享编号收敛。
     * IP/端口只用于过滤掉明显不匹配的配置；匹配不到时保留全部候选，避免 NAT 场景下误杀。
     */
    private List<GbPlatformModel> resolvePlatforms(String platformCode, String remoteIp, Integer remotePort) {
        List<GbPlatformModel> candidates = gbPlatformRepo.findByPlatformIdAndEnabledTrue(platformCode);
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        if (candidates.size() > 1 && StrUtil.isNotBlank(remoteIp)) {
            List<GbPlatformModel> ipMatched = candidates.stream()
                    .filter(p -> StrUtil.equals(p.getServerIp(), remoteIp) || StrUtil.equals(p.getDomain(), remoteIp))
                    .toList();
            if (!ipMatched.isEmpty()) {
                candidates = ipMatched;
            }
        }
        if (candidates.size() > 1 && remotePort != null) {
            List<GbPlatformModel> portMatched = candidates.stream()
                    .filter(p -> p.getServerPort() != null && p.getServerPort().equals(remotePort))
                    .toList();
            if (!portMatched.isEmpty()) {
                candidates = portMatched;
            }
        }
        return candidates;
    }

    /**
     * 确保本平台 ZLM 上确实存在可转发的媒体流，并返回「流实际所在」的节点 ID；
     * 任何一步失败返回 null，由调用方拒绝点播（回 486）。
     *
     * <p>三种来源的处理策略不同：</p>
     * <ul>
     *   <li>GB：国标流由设备推流落地，节点记录在 SsrcManager 中。若因为 ZLM
     *       「无人观看自动断流」被关闭，必须重新向摄像头发 INVITE 点流并等待流就绪，
     *       不能直接 startSendRtp，否则会推一路不存在的流；</li>
     *   <li>PROXY：拉流代理可能没启动，重新 playStreamPull 后等待；</li>
     *   <li>LIVE：推流端负责推流，这里只做有界等待。</li>
     * </ul>
     *
     * <p>stream 参数统一是 ZLM 上的流 ID（GB 为 deviceId_channelCode），
     * 必须和 startSendRtp / stopSendRtp 使用同一个值，否则 BYE 时停不掉。</p>
     */
    private Long ensureStreamReady(GbChannelSourceTypeEnum sourceType, Long sourceId,
                                   String app, String stream, Long nodeId, String channelCode) {
        if (sourceType == GbChannelSourceTypeEnum.GB) {
            // GB 来源：优先复用已有国标点流会话的节点；否则回退到业务配置的节点。
            SsrcInfoBean ssrcInfo = ssrcManager.getSsrcByCode(channelCode);
            Long gbNodeId = ssrcInfo != null && ssrcInfo.getNodeId() != null ? ssrcInfo.getNodeId() : nodeId;
            log.info("[级联点播] GB 流状态检查: app={}, stream={}, ssrcChannelCode={}, ssrc={}, "
                            + "ssrcNodeId={}, fallbackNodeId={}, finalNodeId={}",
                    app, stream, channelCode, ssrcInfo == null ? null : ssrcInfo.getSsrc(),
                    ssrcInfo == null ? null : ssrcInfo.getNodeId(), nodeId, gbNodeId);
            if (isStreamReady(gbNodeId, app, stream)) {
                log.info("[级联点播] GB 流已就绪，复用现有流: app={}, stream={}, nodeId={}", app, stream, gbNodeId);
                return gbNodeId;
            }
            log.info("[级联点播] GB 流未就绪（可能无人观看已断开），重新点流: app={}, stream={}, nodeId={}",
                    app, stream, gbNodeId);
            return reInviteCamera(sourceId, gbNodeId, channelCode);
        }

        if (sourceType == GbChannelSourceTypeEnum.PROXY) {
            if (isStreamReady(nodeId, app, stream)) {
                log.info("[级联点播] PROXY 流已就绪: app={}, stream={}, nodeId={}", app, stream, nodeId);
                return nodeId;
            }
            Optional<StreamPullModel> pullOpt = streamPullRepo.findById(sourceId);
            if (pullOpt.isEmpty()) {
                log.warn("[级联点播] 拉流代理配置不存在: sourceId={}", sourceId);
                return null;
            }
            log.info("[级联点播] PROXY 流未就绪，重新拉流: sourceId={}, app={}, stream={}, nodeId={}",
                    sourceId, app, stream, nodeId);
            streamPullService.playStreamPull(pullOpt.get());
            return waitStreamReady(nodeId, app, stream) ? nodeId : null;
        }

        // LIVE：推流端负责推流，这里只做有界等待，不主动干预。
        log.info("[级联点播] LIVE 流状态检查: app={}, stream={}, nodeId={}", app, stream, nodeId);
        return isStreamReady(nodeId, app, stream) || waitStreamReady(nodeId, app, stream) ? nodeId : null;
    }

    /**
     * 国标流被无人观看断开后，重新向摄像头发 INVITE 点流，返回流真正就绪的节点 ID。
     *
     * <p>不能直接自己拼 INVITE，而是复用 channelService.inviteChannel()：
     * 它负责分配播放 SSRC、负载均衡选节点、发 SDP 并把点流会话写入 SsrcManager。
     * 点流是异步的 —— sendInvite 返回时摄像头还没把 RTP 送上来，所以必须再从
     * SsrcManager 读到「实际落地节点」，然后轮询 ZLM 媒体列表确认流真的到了。</p>
     *
     * <p>注意 SsrcManager 以「摄像头原始通道编号」为 key，不是上级看到的共享编号，
     * 因此这里用 channel.getChannelCode() 查询；共享编号只用于外层日志与共享记录定位。</p>
     */
    private Long reInviteCamera(Long sourceId, Long preferredNodeId, String channelCode) {
        Optional<DeviceChannelModel> channelOpt = channelRepo.findById(sourceId);
        if (channelOpt.isEmpty()) {
            log.warn("[级联点播] 重新点流失败：本地通道记录不存在: sourceId={}, shareChannelCode={}",
                    sourceId, channelCode);
            return null;
        }
        DeviceChannelModel channel = channelOpt.get();
        Optional<DeviceModel> deviceOpt = deviceRepo.findById(channel.getDeviceId());
        if (deviceOpt.isEmpty()) {
            log.warn("[级联点播] 重新点流失败：设备记录不存在: sourceId={}, deviceId={}",
                    sourceId, channel.getDeviceId());
            return null;
        }
        DeviceModel device = deviceOpt.get();
        if (channel.getStatus() == StatusEnum.offline) {
            log.warn("[级联点播] 国标通道离线，无法点流: sourceId={}, deviceId={}, channelCode={}",
                    sourceId, device.getDeviceId(), channel.getChannelCode());
            return null;
        }

        // 复用已有能力：内部会生成播放 SSRC、选节点并向设备发 INVITE
        log.info("[级联点播] 重新向摄像头点流: sourceId={}, deviceId={}, channelCode={}, preferredNodeId={}",
                sourceId, device.getDeviceId(), channel.getChannelCode(), preferredNodeId);
        var playAddr = channelService.inviteChannel(channel);
        if (ObjectUtil.isEmpty(playAddr)) {
            log.warn("[级联点播] 向摄像头点流失败（设备离线或负载均衡无可用节点）: sourceId={}, channelCode={}",
                    sourceId, channel.getChannelCode());
            return null;
        }

        // 点流会话的 SSRC 以摄像头原始 channelCode 为 key 登记，节点信息从其中读取
        SsrcInfoBean ssrcInfo = ssrcManager.getSsrcByCode(channel.getChannelCode());
        Long nodeId = ssrcInfo != null && ssrcInfo.getNodeId() != null
                ? ssrcInfo.getNodeId() : preferredNodeId;
        if (nodeId == null) {
            var balanced = loadBalanceService.executeBalance();
            nodeId = balanced == null ? null : balanced.getId();
        }
        log.info("[级联点播] 摄像头点流已发出: sourceId={}, channelCode={}, playSsrc={}, nodeId={}",
                sourceId, channel.getChannelCode(), ssrcInfo == null ? null : ssrcInfo.getSsrc(), nodeId);

        // 国标流在 ZLM 上标识为 rtp/{deviceId}_{channelCode}，与 source.getStream() 一致
        String gbStream = StrUtil.format("{}_{}", device.getDeviceId(), channel.getChannelCode());
        boolean ready = waitStreamReady(nodeId, "rtp", gbStream);
        log.info("[级联点播] 等待摄像头流结果: ready={}, nodeId={}, app=rtp, stream={}", ready, nodeId, gbStream);
        return ready ? nodeId : null;
    }

    /**
     * 判断 ZLM 上是否存在指定的媒体流。
     * 使用 schema=rtmp 查询 getMediaList（与项目里其它在线状态判断保持一致），
     * app/stream 必须与点流落地时写入 ZLM 的值完全一致，nodeId 为 null 时直接视为未就绪。
     */
    private boolean isStreamReady(Long nodeId, String app, String stream) {
        if (nodeId == null || StrUtil.isBlank(app) || StrUtil.isBlank(stream)) {
            log.debug("[级联点播] 跳过流检查（参数缺失）: nodeId={}, app={}, stream={}", nodeId, app, stream);
            return false;
        }
        Optional<NodeModel> nodeOpt = nodeService.getNode(nodeId);
        if (nodeOpt.isEmpty()) {
            log.warn("[级联点播] 流检查失败：节点不存在: nodeId={}, app={}, stream={}", nodeId, app, stream);
            return false;
        }
        List<StreamInfoBean> media = zlmApiService.getMediaList("rtmp", app, stream, nodeOpt.get());
        boolean ready = media != null && !media.isEmpty();
        log.debug("[级联点播] 流检查: nodeId={}, app={}, stream={}, ready={}", nodeId, app, stream, ready);
        return ready;
    }

    /**
     * 有界轮询等待流就绪。
     * GB 流从摄像头 RTP 到 ZLM 需要时间（INVITE → 200 OK → RTP → 流注册），
     * 不能只查一次就放弃；最多 WAIT_STREAM_TIMES × WAIT_STREAM_INTERVAL_MS（约 10 秒）。
     */
    private boolean waitStreamReady(Long nodeId, String app, String stream) {
        for (int i = 0; i < WAIT_STREAM_TIMES; i++) {
            if (isStreamReady(nodeId, app, stream)) {
                log.info("[级联点播] 流已就绪: nodeId={}, app={}, stream={}, waitedMs={}",
                        nodeId, app, stream, i * WAIT_STREAM_INTERVAL_MS);
                return true;
            }
            try {
                Thread.sleep(WAIT_STREAM_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("[级联点播] 等待流就绪被中断: nodeId={}, app={}, stream={}", nodeId, app, stream);
                return false;
            }
        }
        log.warn("[级联点播] 等待流就绪超时（{}ms）: nodeId={}, app={}, stream={}",
                WAIT_STREAM_TIMES * WAIT_STREAM_INTERVAL_MS, nodeId, app, stream);
        return false;
    }
}
