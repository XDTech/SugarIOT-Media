package org.sugar.media.hooks;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.date.TimeInterval;
import cn.hutool.core.lang.Console;
import cn.hutool.core.map.MapUtil;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.jwt.JWT;
import cn.hutool.jwt.JWTPayload;
import cn.hutool.jwt.JWTUtil;
import cn.hutool.log.StaticLog;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.*;
import org.sugar.media.beans.ResponseBean;
import org.sugar.media.beans.SocketMsgBean;
import org.sugar.media.beans.gb.SsrcInfoBean;
import org.sugar.media.beans.hooks.zlm.*;
import org.sugar.media.enums.AppEnum;
import org.sugar.media.enums.AutoCloseEnum;
import org.sugar.media.enums.SocketMsgEnum;
import org.sugar.media.enums.StatusEnum;
import org.sugar.media.model.TenantModel;
import org.sugar.media.model.gb.DeviceModel;
import org.sugar.media.model.node.NodeModel;
import org.sugar.media.model.record.RecordModel;
import org.sugar.media.model.stream.StreamPullModel;
import org.sugar.media.model.stream.StreamPushModel;
import org.sugar.media.server.WebSocketServer;
import org.sugar.media.service.media.MediaCacheService;
import org.sugar.media.service.media.ZlmApiService;
import org.sugar.media.service.node.ZlmNodeService;
import org.sugar.media.service.record.RecordService;
import org.sugar.media.service.stream.StreamPullService;
import org.sugar.media.service.stream.StreamPushService;
import org.sugar.media.service.tenant.TenantService;
import org.sugar.media.sipserver.manager.SsrcManager;
import org.sugar.media.sipserver.sender.SipRequestSender;
import org.sugar.media.utils.BaseUtil;
import org.sugar.media.utils.JwtUtils;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Date:2024/11/13 18:08:41
 * Author：Tobin
 * Description: zlm hook api
 */

@RestController
@RequestMapping("/zlm")
public class ZlmHookController {


    @Value("${live.enableMp4}")
    private Boolean liveEnableMp4 = false;


    @Value("${live.autoClose}")
    private Boolean liveAutoClose = true;

    @Resource
    private MediaCacheService mediaCacheService;

    @Resource
    private ZlmNodeService zlmNodeService;

    @Resource
    private ZlmApiService zlmApiService;

    @Resource
    private StreamPullService streamPullService;

    @Resource
    private SsrcManager ssrcManager;

    @Resource
    private SipRequestSender sipRequestSender;

    @Resource
    private TenantService tenantService;

    @Resource
    private RecordService recordService;

    @Resource
    private StreamPushService streamPushService;


    @Resource
    private StringRedisTemplate stringRedisTemplate;

    // 服务器定时上报时间，上报间隔可配置，默认10s上报一次
    @PostMapping("/keepalive")
    public ResponseBean keepalive(@RequestBody Map<String, Object> body) {

        Long mediaServerId = Convert.toLong(body.get("mediaServerId"));

        Optional<NodeModel> node = this.zlmNodeService.getNode(mediaServerId);
        if (node.isPresent()) {
            // 如果是false，后续发送上线消息
            boolean online = this.mediaCacheService.isOnline(mediaServerId);

            this.mediaCacheService.setMediaStatus(mediaServerId, StatusEnum.online.getStatus(), node.get().getAliveInterval());
            if (!online) {
                //TODO:发送上线消息
                WebSocketServer.sendSystemMsg(new SocketMsgBean(SocketMsgEnum.mediaOnline, new Date(), node.get().getName(), null));
            }
            this.zlmNodeService.updateHeartbeatTimeById(mediaServerId, new Date());


        }


        return ResponseBean.success();

    }

    // 服务器启动事件，可以用于监听服务器崩溃重启；此事件对回复不敏感。
    @PostMapping("/server/started")
    public ResponseBean started(@RequestBody Map<String, Object> body) {
        StaticLog.info("{}", body);
        Long mediaServerId = Convert.toLong(body.get("mediaServerId"));

        Optional<NodeModel> node = this.zlmNodeService.getNode(mediaServerId);
        if (node.isPresent()) {
            boolean online = this.mediaCacheService.isOnline(mediaServerId);
            this.mediaCacheService.setMediaStatus(mediaServerId, StatusEnum.online.getStatus(), node.get().getAliveInterval());
            if (!online) {
                //TODO:发送上线消息
                StaticLog.info("发送消息");
                WebSocketServer.sendSystemMsg(new SocketMsgBean(SocketMsgEnum.mediaOnline, new Date(), node.get().getName(), null));

            }
            this.zlmNodeService.writeAllAndUpdateTime(node.get());

        }
        return ResponseBean.success();
    }

    /**
     * 播放鉴权hook
     *
     * @param body
     * @return
     */
    @PostMapping("/on_play")
    public ResponseBean onPlay(@RequestBody OnPlayBean body) {

        StaticLog.info("{}：{}", "播放鉴权hook", body.toString());
//        if (body.getApp().equals("rtp")) {
//            return ResponseBean.success();
//        }

        if (body.getApp().equals("record")) return ResponseBean.success();
        Map<String, String> authentication = this.authentication(body.getParams());
        if (MapUtil.isEmpty(authentication)) return ResponseBean.fail();

        return ResponseBean.success();
    }


    @PostMapping("/stream/nof/found")
    public ResponseBean streamNotFound(@RequestBody OnPlayBean body) {
        if (body.getApp().equals("record")) return ResponseBean.success();
        if (body.getApp().equals("rtp")) return ResponseBean.success();
        Console.log("{}===触发流未找到事件", body);

        // 再次鉴权
        TimeInterval timer = DateUtil.timer();
        Map<String, String> authentication = this.authentication(body.getParams());

        Console.log("=========");
        Console.log(authentication);
        Console.log("===========");


        if (MapUtil.isEmpty(authentication)) return ResponseBean.fail();


        JWT parseToken = JWTUtil.parseToken(authentication.get("sign"));
        Object streamId = parseToken.getPayload("streamId");

        if (ObjectUtil.isEmpty(streamId)) {

            Console.log("stream is empty {}", streamId);
            return ResponseBean.fail();
        }
        ;


        Console.log("{}====鉴权耗时", timer.intervalRestart());
        //判断流媒体是否在线
        boolean online = this.mediaCacheService.isOnline(Convert.toLong(body.getMediaServerId()));

        if (!online) return ResponseBean.fail();


        Optional<NodeModel> node = this.zlmNodeService.getNode(Convert.toLong(body.getMediaServerId()));

        if (node.isEmpty()) return ResponseBean.fail();


        Console.log("{}====节点耗时", timer.intervalRestart());


        Optional<StreamPullModel> streamPullModel = this.streamPullService.getMStreamPull(Convert.toLong(streamId));

        if (streamPullModel.isEmpty()) {
            return ResponseBean.fail();
        }


        Console.log("{}====stream耗时", timer.intervalRestart());
        // 拉流

        CommonBean commonBean = this.zlmApiService.addStreamProxy(streamPullModel.get(), node.get());

        Console.log("{}====拉流耗时", timer.intervalRestart());

        if (commonBean.getCode().equals(0)) {
            // 在此处更新节点
            streamPullModel.get().setStreamKey(Convert.toStr(commonBean.getData().get("key")));
            this.streamPullService.updateMStreamPull(streamPullModel.get());

        }
        return ResponseBean.createResponseBean(commonBean.getCode(), commonBean.getMsg());
    }


    // 离线
    @PostMapping("/server/exited")
    public ResponseBean exited(@RequestBody Map<String, Object> body) {
        StaticLog.info("{}", body);
        Long mediaServerId = Convert.toLong(body.get("mediaServerId"));

        Optional<NodeModel> node = this.zlmNodeService.getNode(mediaServerId);
        if (node.isPresent()) {
            this.mediaCacheService.removeMediaStatus(mediaServerId);
        }
        return ResponseBean.success();
    }


    /**
     * 无人观看事件，关闭流
     *
     * @param body
     * @return
     */
    @PostMapping("/stream/none/reader")
    public Map<String, Object> on_stream_none_reader(@RequestBody OnPlayBean body) {
        Map<String, Object> map = new HashMap<>();
        StaticLog.info("{}。{}", "触发无人观看事件", body);

        map.put("code", 0);
        // 关闭
        map.put("close", true);

        switch (body.getApp()) {
            case "rtp" -> {
                // ========== 国标（GB28181）流无人观看处理 ==========
                // app=rtp 的流由下级推流方（国标设备，或通过国标注册进来的下级平台）推上来，
                // 流名格式为 {deviceId}_{channelCode}。
                // 无人观看时除了让 ZLM 关闭流，还必须给推流方发送 BYE 通知其停止推流，
                // 否则下级会持续推流，浪费带宽和媒体节点资源。
                String streamName = body.getStream();
                StaticLog.info("[国标无人观看] 检测到国标流无人观看: app={}, stream={}, mediaServerId={}, vhost={}",
                        body.getApp(), streamName, body.getMediaServerId(), body.getVhost());

                // 解析流名，兼容异常格式（避免 split("_")[1] 越界导致整个 hook 抛异常）
                String deviceCode = null;
                String channelCode = null;
                if (StrUtil.isNotBlank(streamName)) {
                    String[] parts = streamName.split("_", 2);
                    if (parts.length == 2) {
                        deviceCode = parts[0];
                        channelCode = parts[1];
                    } else {
                        // 兜底：流名只带通道编码时，仍然尝试按整个流名查找点流会话
                        channelCode = streamName;
                    }
                }
                StaticLog.info("[国标无人观看] 流名解析结果: deviceCode={}, channelCode={}", deviceCode, channelCode);

                // 查找点流会话：优先按 channelCode（点流时 SsrcManager 的 key 就是通道编码），
                // 查不到时兜底按 deviceCode 再查一次，尽可能拿到 dialog 给推流方发 BYE。
                SsrcInfoBean ssrcInfoBean = null;
                if (StrUtil.isNotBlank(channelCode)) {
                    ssrcInfoBean = this.ssrcManager.getSsrcByCode(channelCode);
                }
                if (ssrcInfoBean == null && StrUtil.isNotBlank(deviceCode)) {
                    ssrcInfoBean = this.ssrcManager.getSsrcByCode(deviceCode);
                }

                if (ObjectUtil.isEmpty(ssrcInfoBean)) {
                    // 会话已释放（或服务重启导致内存会话丢失）时无法构造带 dialog 的 BYE，
                    // 此时仍保持 map.close=true 关闭 ZLM 流，并记录详细日志便于溯源。
                    StaticLog.warn("[国标无人观看] 未找到点流会话，无法通知推流方停止推流: "
                                    + "deviceCode={}, channelCode={}, stream={}, mediaServerId={}",
                            deviceCode, channelCode, streamName, body.getMediaServerId());
                    break;
                }

                StaticLog.info("[国标无人观看] 命中点流会话: channelCode={}, ssrc={}, deviceCode={}, device={}:{}, autoClose={}",
                        ssrcInfoBean.getChannelCode(), ssrcInfoBean.getSsrc(), ssrcInfoBean.getDeviceCode(),
                        ssrcInfoBean.getDeviceHost(), ssrcInfoBean.getDevicePort(), ssrcInfoBean.getAutoClose());

                if (ssrcInfoBean.getAutoClose() == AutoCloseEnum.ignore) {
                    // autoClose=ignore：业务配置为不自动断流，保持流又不通知推流方停止推流
                    StaticLog.info("[国标无人观看] autoClose=ignore，不关闭流也不通知推流方: channelCode={}", channelCode);
                    map.put("close", false);// 不关闭
                } else {
                    // 国标流：给下级推流方发送 BYE，通知其停止推流（关闭本地流由 map.close=true 完成）
                    StaticLog.info("[国标无人观看] 发送 BYE 通知推流方停止推流: channelCode={}, ssrc={}, device={}:{}",
                            channelCode, ssrcInfoBean.getSsrc(), ssrcInfoBean.getDeviceHost(), ssrcInfoBean.getDevicePort());
                    this.sipRequestSender.sendBye(ssrcInfoBean);
                }
            }

            case "proxy" -> {

                // 重置拉流代理
                /// 查询是哪个node

                Optional<NodeModel> node = this.zlmNodeService.getNode(Convert.toLong(body.getMediaServerId()));
                if (node.isPresent()) {

                    StreamPullModel streamPullModel = this.streamPullService.onlyStream(body.getApp(), body.getStream());

                    if (ObjectUtil.isNotEmpty(streamPullModel)) {

                        if (streamPullModel.getAutoClose() == AutoCloseEnum.ignore) {
                            map.put("close", false);
                            break;
                        }

                        this.streamPullService.resetStream(streamPullModel);


                    }
                }


            }

            case "live" -> {
                map.put("close", this.liveAutoClose);
            }
            default -> map.put("close", true);
        }


        return map;

    }

    /**
     * 流量统计事件
     *
     * @param data
     * @return
     */
    @PostMapping("/on/flow/report")
    public ResponseBean on_flow_report(@RequestBody FlowReportBean data) {

        StaticLog.warn("流量统计事件：{}", data.toString());

        return ResponseBean.success();
    }

    // 流改变事件
    @PostMapping("/on_stream_changed")
    public ResponseBean on_stream_changed(@RequestBody Map<String, Object> data) {

        StaticLog.warn("流改变事件：{}", data.toString());

        if (data.get("app").equals("rtp")) {


            String key = StrUtil.format("{}_{}", data.get("app"), data.get("stream"));
            // 是否需要异步录制流
            String path = this.stringRedisTemplate.opsForValue().get(key);

            if (StrUtil.isNotEmpty(path)) {
                // 需要录制
                Optional<NodeModel> mediaServerId = this.zlmNodeService.getNode(Convert.toLong(data.get("mediaServerId")));
                mediaServerId.ifPresent(nodeModel -> this.zlmApiService.startRecord(data.get("app").toString(), data.get("stream").toString(), nodeModel, path));
                this.stringRedisTemplate.delete(key);

            }


        }
        return ResponseBean.success();
    }


    @PostMapping("/on_record_mp4")
    public ResponseBean on_record_mp4(@RequestBody HookRecordBean data) {

        StaticLog.info("mp4录制回调{}", data);

        RecordModel recordModel = new RecordModel();

        BeanUtil.copyProperties(data, recordModel);

        // 解析tenant id
        String tenantCode = "0";
        if (data.getApp().equals("rtp")) {
            String deviceId = data.getStream().split("_")[0];

            tenantCode = deviceId.substring(0, 6);


        } else {
            // 通过截取方式获取租户code
            tenantCode = data.getStream().split("_")[0];

            recordModel.setUrl(tenantCode + "/" + recordModel.getUrl());
        }


        TenantModel tenant = this.tenantService.getTenant(Convert.toInt(tenantCode));

        if (ObjectUtil.isNotEmpty(tenant)) {
            recordModel.setTenantId(tenant.getId());
            this.recordService.createRecord(recordModel);
        }


        return ResponseBean.success();
    }


    @PostMapping("/on_publish")
    public PublishAckBean on_publish(@RequestBody PublishBean data) {

        StaticLog.info("推流鉴权{}", data);

        // 判断rtp
        PublishAckBean publishAckBean = new PublishAckBean();
        publishAckBean.setEnableMp4(false); //默认关闭录制

        StreamPushModel streamPushModel = new StreamPushModel();

        publishAckBean.setCode(0);
        switch (data.getApp()) {
            case "rtp" -> {
                String ssrc = BaseUtil.hex2ssrc(data.getStream());
                SsrcInfoBean ssrcInfoBean = this.ssrcManager.getSsrc(ssrc);
                if (ObjectUtil.isEmpty(ssrcInfoBean)) {
                    publishAckBean.setCode(-1);
                    publishAckBean.setMsg("auth error");
                    break;
                }


                //    publishAckBean.setAutoClose(false);
                publishAckBean.setStreamReplace(StrUtil.format("{}_{}", ssrcInfoBean.getDeviceCode(), ssrcInfoBean.getChannelCode()));


                streamPushModel.setTypes(AppEnum.rtp);
                streamPushModel.setTenantId(ssrcInfoBean.getTenantId());
                streamPushModel.setStream(publishAckBean.getStreamReplace());
                streamPushModel.setRelevanceId(ssrcInfoBean.getChannelId());
                publishAckBean.setEnableMp4(ssrcInfoBean.isEnableMp4());

                streamPushModel.setName(ssrcInfoBean.getName());

            }
            case "live" -> {
                // 其他方式推流，鉴权app 统一为live，参数固定位sign=666
                //
                Map<String, String> paramMap = BaseUtil.paramConvertToMap(data.getParams());
                if (!paramMap.containsKey("sign")) {
                    publishAckBean.setCode(-1);
                    publishAckBean.setMsg("auth error");

                    break;
                }
                if (!paramMap.get("sign").equals("666")) {
                    publishAckBean.setCode(-1);
                    publishAckBean.setMsg("auth error");

                    break;
                }

                try {

                    Integer code = Convert.toInt(data.getStream().split("_")[0]);

                    TenantModel tenant = this.tenantService.getTenant(code);
                    if (ObjectUtil.isEmpty(tenant)) {
                        publishAckBean.setCode(-1);
                        publishAckBean.setMsg("auth error");

                        break;
                    }

                    String savePath = this.zlmApiService.getSavePath(code);
                    publishAckBean.setMp4SavePath(savePath);
                    streamPushModel.setTypes(AppEnum.live);
                    streamPushModel.setTenantId(tenant.getId());
                    streamPushModel.setStream(data.getStream());
                    streamPushModel.setName(data.getStream());
                    publishAckBean.setEnableMp4(this.liveEnableMp4);


                } catch (Exception e) {

                    publishAckBean.setCode(-1);
                    publishAckBean.setMsg("auth error");
                }


            }

            default -> {
                publishAckBean.setCode(-1);
                publishAckBean.setMsg("auth error");
            }
        }

        if (publishAckBean.getCode() == 0) {
            publishAckBean.setAddMuteAudio(true);
            publishAckBean.setContinuePushMs(10000);
            publishAckBean.setEnableAudio(true);
            publishAckBean.setEnableFmp4(true);
            publishAckBean.setEnableHls(false);
            publishAckBean.setEnableHlsFmp4(false);
            publishAckBean.setEnableRtmp(true);
            publishAckBean.setEnableRtsp(true);
            publishAckBean.setEnableTs(true);
            publishAckBean.setModifyStamp(2);
            publishAckBean.setMp4AsPlayer(true);
            publishAckBean.setAutoClose(false);
            publishAckBean.setMp4MaxSecond(3600);

            // 推流


            streamPushModel.setNodeId(Convert.toLong(data.getMediaServerId()));

            streamPushModel.setApp(data.getApp());

            streamPushModel.setParams(data.getParams());

            streamPushModel.setSchema(data.getSchema());
            streamPushModel.setOriginType(data.getOriginType());
            streamPushModel.setOriginTypeStr(data.getOriginTypeStr());

            StreamPushModel pushModel = this.streamPushService.onlyPushStream(data.getApp(), streamPushModel.getStream(), streamPushModel.getTenantId());

            if (ObjectUtil.isNotEmpty(pushModel)) {
                streamPushModel.setId(pushModel.getId());
                streamPushModel.setName(pushModel.getName()); // 不再重新赋值名字

            }

            streamPushModel.setPushAt(new Date());

            this.streamPushService.createPushStream(streamPushModel);


        }


        return publishAckBean;
    }


    /**
     * 根据参数鉴权
     *
     * @return
     */
    private Map<String, String> authentication(String param) {
        Map<String, String> stringMap = BaseUtil.paramConvertToMap(param);


        if (MapUtil.isEmpty(stringMap) || !stringMap.containsKey("sign")) {
            return null;
        }

        boolean sign = JwtUtils.verifyToken(stringMap.get("sign"));

        if (!sign) return null;

        return stringMap;
    }

}
