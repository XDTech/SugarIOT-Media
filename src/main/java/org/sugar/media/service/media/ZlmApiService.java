package org.sugar.media.service.media;


import cn.hutool.core.convert.Convert;
import cn.hutool.core.lang.Console;
import cn.hutool.core.util.ArrayUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.log.StaticLog;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import org.sugar.media.beans.hooks.zlm.*;
import org.sugar.media.enums.AutoCloseEnum;
import org.sugar.media.enums.SyncEnum;
import org.sugar.media.model.TenantModel;
import org.sugar.media.model.node.NodeModel;
import org.sugar.media.model.stream.StreamPullModel;
import org.sugar.media.service.tenant.TenantService;
import org.sugar.media.utils.BaseUtil;

import java.util.*;

@Service
public class ZlmApiService {


    @Autowired
    public RestTemplate restTemplate;


    @Value("${server.port}")
    private Integer serverPort;

    @Value("${server.ip}")
    private String serverIp;


    @Resource
    private TenantService tenantService;

    public static String savePathPrefix = "www";

    // 创建一个新的zlm实例时，应当初始化该方法


    public boolean syncZlmConfig(NodeModel nodeModel, SyncEnum types) {
        // set config
        String host = StrUtil.format("http://{}:{}", nodeModel.getIp(), nodeModel.getHttpPort());

        try {
            HttpHeaders headers = new HttpHeaders();

            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(host + "/index/api/setServerConfig");

            // add param
            builder.queryParam("secret", nodeModel.getSecret());


            if (types.equals(SyncEnum.hook)) {
                this.createHookConfig(nodeModel, builder);
            }


            if (types.equals(SyncEnum.base)) {
                this.createBaseConfig(nodeModel, builder);
            }
            if (types.equals(SyncEnum.all)) {
                this.createBaseConfig(nodeModel, builder);
                this.createHookConfig(nodeModel, builder);
            }

            StaticLog.info("{}", builder.toUriString());


            //r
            Map<String, String> reqMap = new HashMap<>();
            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<Map> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, Map.class);

            StaticLog.info("{}", exchange.getStatusCode());

            Object code = exchange.getBody().get("code");
            if (Convert.toInt(code).equals(0)) {
                return true;
            }

            return false;

        } catch (Exception e) {

            e.printStackTrace();
            return false;

        }

    }

    private void createHookConfig(NodeModel nodeModel, UriComponentsBuilder builder) {
        Map<String, String> confMap = new HashMap<>();

        String host = StrUtil.format("http://{}:{}", this.serverIp, this.serverPort);

        //    confMap.put("api.secret",nodeModel.getId().toString());
        builder.queryParam("http.sslport", nodeModel.getHttpsPort().toString());
        builder.queryParam("http.port", nodeModel.getHttpPort().toString());
        builder.queryParam("http.notFound", "资源未找到");
        // 是否启用hook事件，启用后，推拉流都将进行鉴权
        builder.queryParam("hook.enable", "1");

        // 关闭hls 否则会自动录制
        builder.queryParam("protocol.enable_hls", "0");

        // 是否将mp4录制当做观看者
        builder.queryParam("protocol.mp4_as_player", "1");

        // 服务器唯一id，用于触发hook时区别是哪台服务器
        builder.queryParam("general.mediaServerId", nodeModel.getId().toString());

        // 服务器启动报告，可以用于服务器的崩溃重启事件监听
        builder.queryParam("hook.on_server_started", host + "/zlm/server/started");

        builder.queryParam("hook.on_server_exited", host + "/zlm/server/exited");
        //
        builder.queryParam("hook.on_server_keepalive", host + "/zlm/keepalive");

        // 鉴权
        builder.queryParam("hook.on_play", host + "/zlm/on_play");

        // 流未找到
        builder.queryParam("hook.on_stream_not_found", host + "/zlm/stream/nof/found");

        // 无人观看事件
        builder.queryParam("hook.on_stream_none_reader", host + "/zlm/stream/none/reader");

        // 流量统计事件
        builder.queryParam("hook.on_flow_report", host + "/zlm/on/flow/report");


        // mp4 录制回调

        builder.queryParam("hook.on_record_mp4", host + "/zlm/on_record_mp4");

        // 推流鉴权（推到zlm的流）

        builder.queryParam("hook.on_publish", host + "/zlm/on_publish");

        // 流改变事件

        builder.queryParam("hook.on_stream_changed", host + "/zlm/on_stream_changed");


    }

    private void createBaseConfig(NodeModel nodeModel, UriComponentsBuilder builder) {

        builder.queryParam("rtmp.port", nodeModel.getRtmpPort());
        //
        builder.queryParam("rtsp.port", nodeModel.getRtspPort());
        builder.queryParam("hook.timeoutSec", nodeModel.getTimeoutSec());
        builder.queryParam("hook.alive_interval", nodeModel.getAliveInterval());


    }

    private String createZlmHost(NodeModel nodeModel) {
        return StrUtil.format("http://{}:{}", nodeModel.getIp(), nodeModel.getHttpPort());
    }

    // 获取服务器api列表(getApiList)
    public List<String> getApiList(NodeModel nodeModel) {

        try {
            HttpHeaders headers = new HttpHeaders();

            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/getApiList");

            // add param
            builder.queryParam("secret", nodeModel.getSecret());
            Map<String, Object> reqMap = new HashMap<>();
            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<Map> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, Map.class);

            return Convert.toList(String.class, exchange.getBody().get("data"));

        } catch (Exception e) {

            e.printStackTrace();
            return null;

        }


    }

    // 获取服务配置
    public ZlmRemoteConfigBean getServerConfig(NodeModel nodeModel) {

        try {
            HttpHeaders headers = new HttpHeaders();

            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/getServerConfig");

            // add param
            builder.queryParam("secret", nodeModel.getSecret());
            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<ZlmRemoteConfigBean> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, ZlmRemoteConfigBean.class);

            return exchange.getBody();

        } catch (Exception e) {

            e.printStackTrace();
            return null;

        }


    }


    public CommonBean restartServer(NodeModel nodeModel) {

        try {
            HttpHeaders headers = new HttpHeaders();

            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/restartServer");

            // add param
            builder.queryParam("secret", nodeModel.getSecret());
            Map<String, Object> reqMap = new HashMap<>();
            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<CommonBean> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, CommonBean.class);

            return exchange.getBody();

        } catch (Exception e) {

            e.printStackTrace();
            return null;

        }


    }

    public CommonBean addStreamProxy(StreamPullModel pullModel, NodeModel nodeModel) {

        try {
            HttpHeaders headers = new HttpHeaders();

            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/addStreamProxy");

            Optional<TenantModel> tenant = this.tenantService.getTenant(pullModel.getTenantId());

            if (tenant.isEmpty()) {
                CommonBean commonBean = new CommonBean();
                commonBean.setCode(-1);
                commonBean.setMsg("tenant not found");
                return commonBean;
            }

            // add param
            builder.queryParam("secret", nodeModel.getSecret());
            builder.queryParam("vhost", pullModel.getVhost());
            builder.queryParam("app", pullModel.getApp());
            builder.queryParam("stream", pullModel.getStream());
            builder.queryParam("url", pullModel.getUrl());
            builder.queryParam("mp4_save_path", this.getSavePath(tenant.get().getCode()));
//            builder.queryParam("hls_save_path", this.getSavePath(tenant.get().getCode()));
            builder.queryParam("timeout_sec", pullModel.getTimeoutSec());
            builder.queryParam("enable_rtsp", BaseUtil.convertBool(pullModel.isEnableRtsp()));
            builder.queryParam("enable_hls", BaseUtil.convertBool(pullModel.isEnableHls()));
            builder.queryParam("enable_rtmp", BaseUtil.convertBool(pullModel.isEnableRtmp()));
            builder.queryParam("enable_mp4", BaseUtil.convertBool(pullModel.isEnableMp4()));
            builder.queryParam("enable_ts", BaseUtil.convertBool(pullModel.isEnableTs()));
            builder.queryParam("enable_fmp4", BaseUtil.convertBool(pullModel.isEnableFmp4()));
            builder.queryParam("enable_audio", BaseUtil.convertBool(pullModel.isEnableAudio()));
            builder.queryParam("add_mute_audio", BaseUtil.convertBool(pullModel.isAddMuteAudio()));
            builder.queryParam("mp4_max_second", pullModel.getMp4MaxSecond());
            builder.queryParam("mp4_as_player", true);

            if (pullModel.getAutoClose().equals(AutoCloseEnum.yes)) {
                builder.queryParam("auto_close", "1");

            } else if (pullModel.getAutoClose().equals(AutoCloseEnum.no)) {
                builder.queryParam("auto_close", "0");
            }
            StaticLog.info("{}", builder.toUriString());
            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<CommonBean> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, CommonBean.class);

            return exchange.getBody();

        } catch (Exception e) {

            CommonBean commonBean = new CommonBean();
            commonBean.setCode(-1);
            commonBean.setMsg(e.getMessage());

            e.printStackTrace();
            return commonBean;

        }


    }


    public CommonBean closeStreamProxy(StreamPullModel pullModel, NodeModel nodeModel) {

        try {
            HttpHeaders headers = new HttpHeaders();

            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/delStreamProxy");

            // add param
            builder.queryParam("secret", nodeModel.getSecret());
            builder.queryParam("key", pullModel.getStreamKey());

            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<CommonBean> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, CommonBean.class);

            return exchange.getBody();

        } catch (Exception e) {

            CommonBean commonBean = new CommonBean();
            commonBean.setCode(-1);
            commonBean.setMsg(e.getMessage());

            e.printStackTrace();
            return commonBean;

        }
    }

    /**
     * 获取拉流代理
     */
    public StreamProxyInfoBean getStreamProxyInfo(String streamkey, NodeModel nodeModel) {

        try {
            HttpHeaders headers = new HttpHeaders();

            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/getProxyInfo");

            // add param
            builder.queryParam("secret", nodeModel.getSecret());
            builder.queryParam("key", streamkey);

            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<StreamProxyInfoBean> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, StreamProxyInfoBean.class);

            return exchange.getBody();

        } catch (Exception e) {

            StreamProxyInfoBean streamProxyInfoBean = new StreamProxyInfoBean();
            streamProxyInfoBean.setCode(-1);


            e.printStackTrace();
            return streamProxyInfoBean;

        }

    }


    public CloseStreamBean closeSteam(String app, String stream, NodeModel nodeModel) {

        try {
            HttpHeaders headers = new HttpHeaders();

            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/close_streams");

            // add param
            builder.queryParam("secret", nodeModel.getSecret());
            builder.queryParam("app", app);
            builder.queryParam("stream", stream);
            builder.queryParam("force", 1);

            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<CloseStreamBean> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, CloseStreamBean.class);

            return exchange.getBody();

        } catch (Exception e) {

            CloseStreamBean commonBean = new CloseStreamBean();
            commonBean.setCode(-1);


            e.printStackTrace();
            return commonBean;

        }
    }


    public List<StreamInfoBean> getMediaList(String schema, String app, String stream, NodeModel nodeModel) {

        try {
            HttpHeaders headers = new HttpHeaders();

            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/getMediaList");

            // add param
            builder.queryParam("secret", nodeModel.getSecret());

            if (StrUtil.isNotBlank(schema)) {
                builder.queryParam("schema", schema);
            }
            if (StrUtil.isNotBlank(app)) {
                builder.queryParam("app", app);
            }
            if (StrUtil.isNotBlank(stream)) {
                builder.queryParam("stream", stream);
            }

            builder.queryParam("vhost", nodeModel.getVhost());

            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<StreamInfoRootBean> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, StreamInfoRootBean.class);

            Console.log(exchange);

            if (Objects.requireNonNull(exchange.getBody()).getCode() == 0 && ArrayUtil.isNotEmpty(exchange.getBody().getData())) {
                return exchange.getBody().getData();
            }

            return null;

        } catch (Exception e) {


            return null;

        }
    }


    public String getSavePath(Integer tenantCode) {

        return StrUtil.format("{}/{}", savePathPrefix, tenantCode);

    }


    // 开启流的录制

    public BaseBean startRecord(String app, String stream, NodeModel nodeModel, String customPath) {

        try {
            HttpHeaders headers = new HttpHeaders();

            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/startRecord");

            // add param
            builder.queryParam("secret", nodeModel.getSecret());
            builder.queryParam("app", app);
            builder.queryParam("stream", stream);
            builder.queryParam("vhost", "__defaultVhost__");
            // 0为hls，1为mp4	0/1
            builder.queryParam("type", 1);

            if (StrUtil.isNotEmpty(customPath)) {
                builder.queryParam("customized_path", savePathPrefix + "/" + customPath);
            }

            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<BaseBean> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, BaseBean.class);


            Console.log(exchange.getBody());
            return exchange.getBody();

        } catch (Exception e) {
            e.printStackTrace();

            BaseBean baseBean = new BaseBean();
            baseBean.setCode(-1);
            baseBean.setResult(false);


            return baseBean;

        }
    }


    // 关闭流录制

    public BaseBean closeRecord(String app, String stream, NodeModel nodeModel) {

        try {
            HttpHeaders headers = new HttpHeaders();

            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/stopRecord");

            // add param
            builder.queryParam("secret", nodeModel.getSecret());
            builder.queryParam("app", app);
            builder.queryParam("stream", stream);
            builder.queryParam("vhost", "__defaultVhost__");
            // 0为hls，1为mp4	0/1
            builder.queryParam("type", 1);

            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<BaseBean> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, BaseBean.class);

            return exchange.getBody();

        } catch (Exception e) {

            BaseBean baseBean = new BaseBean();
            baseBean.setCode(-1);
            baseBean.setResult(false);


            e.printStackTrace();
            return baseBean;

        }
    }


    // 查询mp4 file

    public RecordBean getMp4File(NodeModel nodeModel, String app, String stream, String period, String customized_path) {
        try {
            HttpHeaders headers = new HttpHeaders();
            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/getMP4RecordFile");
            // add param
            builder.queryParam("secret", nodeModel.getSecret());
            builder.queryParam("app", app);
            builder.queryParam("stream", stream);
            builder.queryParam("vhost", "__defaultVhost__");
            if (StrUtil.isNotEmpty(period)) {
                builder.queryParam("period", period);
            }
            if (StrUtil.isNotEmpty(customized_path)) {
                builder.queryParam("customized_path", customized_path);
            }
            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<RecordBean> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, RecordBean.class);

            return exchange.getBody();

        } catch (Exception e) {

            RecordBean baseBean = new RecordBean();
            baseBean.setCode(-1);

            e.printStackTrace();
            return baseBean;

        }
    }


    /**
     * 删除单个录像文件（ZLMediaKit /index/api/deleteRecordFile）。
     *
     * <p>按 folder + file_name 精确定位到具体文件，绝不使用目录删除或模糊匹配。</p>
     *
     * @param nodeModel ZLM 节点
     * @param folder    录像文件所在目录（对应 RecordModel.folder 或从 filePath 解析）
     * @param fileName  录像文件名（对应 RecordModel.fileName）
     * @return ZLM 返回结果；code=0 表示删除成功，code=-2 通常表示文件不存在
     */
    public CommonBean deleteRecordFile(NodeModel nodeModel, String folder, String fileName) {
        try {
            UriComponentsBuilder builder = UriComponentsBuilder
                    .fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/deleteRecordFile");

            builder.queryParam("secret", nodeModel.getSecret());
            builder.queryParam("folder", folder);
            builder.queryParam("file_name", fileName);

            HttpHeaders headers = new HttpHeaders();
            HttpEntity<?> entity = new HttpEntity<>(headers);
            ResponseEntity<CommonBean> exchange = restTemplate.exchange(
                    builder.toUriString(), HttpMethod.GET, entity, CommonBean.class);

            CommonBean result = exchange.getBody();
            if (result == null) {
                CommonBean bean = new CommonBean();
                bean.setCode(-1);
                bean.setMsg("ZLM返回数据为空");
                return bean;
            }
            return result;
        } catch (Exception e) {
            StaticLog.error("删除ZLM录像文件失败: folder={}, fileName={}, err={}", folder, fileName, e.getMessage());
            CommonBean bean = new CommonBean();
            bean.setCode(-1);
            bean.setMsg(e.getMessage());
            return bean;
        }
    }

    /**
     * 启动 PS-RTP 推流
     *
     * @param nodeModel ZLM节点
     * @param vhost     虚拟主机
     * @param app       应用名
     * @param stream    流ID
     * @param ssrc      RTP SSRC
     * @param dstUrl    目标IP或域名
     * @param dstPort   目标端口
     * @param isUdp     是否UDP模式，1=UDP，0=TCP
     * @param srcPort   本地发送端口，0或null表示随机
     * @param pt        RTP Payload Type，默认96
     * @param usePs     负载类型，1=PS，0=ES
     * @param onlyAudio 是否仅发送音频，仅usePs=0时有效
     */
    public StartSendRtpBean startSendRtp(NodeModel nodeModel, String vhost, String app, String stream, String ssrc, String dstUrl, Integer dstPort, Integer isUdp, Integer srcPort, Integer pt, Integer usePs, Integer onlyAudio) {

        try {
            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/startSendRtp");

            builder.queryParam("secret", nodeModel.getSecret());
            builder.queryParam("vhost", StrUtil.blankToDefault(vhost, "__defaultVhost__"));
            builder.queryParam("app", app);
            builder.queryParam("stream", stream);
            builder.queryParam("ssrc", ssrc);
            builder.queryParam("dst_url", dstUrl);
            builder.queryParam("dst_port", dstPort);

            // UDP/TCP
            builder.queryParam("is_udp", isUdp == null ? 0 : isUdp);

            // 可选参数
            if (srcPort != null) {
                builder.queryParam("src_port", srcPort);
            }

            builder.queryParam("pt", pt == null ? 96 : pt);
            builder.queryParam("use_ps", usePs == null ? 1 : usePs);

            if (Integer.valueOf(0).equals(usePs)) {
                builder.queryParam("only_audio", onlyAudio == null ? 0 : onlyAudio);
            }

            HttpHeaders headers = new HttpHeaders();
            HttpEntity<?> entity = new HttpEntity<>(headers);

            ResponseEntity<StartSendRtpBean> exchange = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, entity, StartSendRtpBean.class);

            StartSendRtpBean result = exchange.getBody();

            if (result == null) {
                StartSendRtpBean bean = new StartSendRtpBean();
                bean.setCode(-1);
                bean.setMsg("ZLM返回数据为空");
                return bean;
            }

            return result;

        } catch (Exception e) {
            StaticLog.error("启动ZLM RTP推流失败: {}", e.getMessage());

            StartSendRtpBean bean = new StartSendRtpBean();
            bean.setCode(-1);
            bean.setMsg(e.getMessage());
            return bean;
        }
    }


    /**
     * 停止 PS-RTP 推流
     *
     * @param nodeModel ZLM节点
     * @param vhost     虚拟主机
     * @param app       应用名
     * @param stream    流ID
     * @param ssrc      RTP SSRC，为空时关闭该流所有RTP推流
     */
    public CommonBean stopSendRtp(
            NodeModel nodeModel,
            String vhost,
            String app,
            String stream,
            String ssrc) {

        try {
            UriComponentsBuilder builder = UriComponentsBuilder
                    .fromHttpUrl(this.createZlmHost(nodeModel) + "/index/api/stopSendRtp");

            builder.queryParam("secret", nodeModel.getSecret());
            builder.queryParam("vhost", StrUtil.blankToDefault(vhost, "__defaultVhost__"));
            builder.queryParam("app", app);
            builder.queryParam("stream", stream);

            // 指定SSRC时关闭对应推流，不传则关闭该流所有RTP推流
            if (StrUtil.isNotBlank(ssrc)) {
                builder.queryParam("ssrc", ssrc);
            }

            HttpHeaders headers = new HttpHeaders();
            HttpEntity<?> entity = new HttpEntity<>(headers);

            ResponseEntity<CommonBean> exchange = restTemplate.exchange(
                    builder.toUriString(),
                    HttpMethod.GET,
                    entity,
                    CommonBean.class
            );

            CommonBean result = exchange.getBody();

            if (result == null) {
                CommonBean bean = new CommonBean();
                bean.setCode(-1);
                bean.setMsg("ZLM返回数据为空");
                return bean;
            }

            return result;

        } catch (Exception e) {
            StaticLog.error("停止ZLM RTP推流失败: {}", e.getMessage());

            CommonBean bean = new CommonBean();
            bean.setCode(-1);
            bean.setMsg(e.getMessage());
            return bean;
        }
    }
}
