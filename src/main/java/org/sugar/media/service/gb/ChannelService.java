package org.sugar.media.service.gb;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.sugar.media.beans.ResponseBean;
import org.sugar.media.beans.gb.ChannelBean;
import org.sugar.media.beans.gb.DeviceBean;
import org.sugar.media.beans.gb.SsrcInfoBean;
import org.sugar.media.beans.hooks.zlm.StreamInfoBean;
import org.sugar.media.enums.NetworkEnum;
import org.sugar.media.enums.StatusEnum;
import org.sugar.media.model.gb.DeviceChannelModel;
import org.sugar.media.model.gb.DeviceModel;
import org.sugar.media.model.node.NodeModel;
import org.sugar.media.repository.gb.ChannelRepo;
import org.sugar.media.repository.gb.DeviceRepo;
import org.sugar.media.service.LoadBalanceService;
import org.sugar.media.service.media.ZlmApiService;
import org.sugar.media.service.node.NodeService;
import org.sugar.media.sipserver.manager.SipCacheService;
import org.sugar.media.sipserver.manager.SsrcManager;
import org.sugar.media.sipserver.sender.SipRequestSender;
import org.sugar.media.utils.JwtUtils;

import java.util.*;

/**
 * Date:2024/12/21 11:41:54
 * Author：Tobin
 * Description:
 */

@Slf4j
@Service
public class ChannelService {

    /** 页面点播时等待 RTP 流真正到达 ZLM 的最大次数与间隔（约 15 秒） */
    private static final int INVITE_WAIT_STREAM_TIMES = 30;
    private static final long INVITE_WAIT_STREAM_INTERVAL_MS = 500;

    @Resource
    private ChannelRepo channelRepo;

    @Resource
    private NodeService nodeService;

    @Resource
    private SsrcManager ssrcManager;

    @Resource
    private SipRequestSender sipRequestSender;

    @Resource
    private DeviceRepo deviceRepo;

    @Resource
    private SipCacheService sipCacheService;

    @Resource
    private LoadBalanceService loadBalanceService;

    @Resource
    private ZlmApiService zlmApiService;


    public List<DeviceChannelModel> getDeviceChannelList(Long deviceId) {

        return this.channelRepo.findByDeviceId(deviceId);


    }

    public List<DeviceChannelModel> getChannelList(Long tenantId) {

        return this.channelRepo.findByTenantId(tenantId);


    }

    public Optional<DeviceChannelModel> getChannel(Long channelId) {

        return this.channelRepo.findById(channelId);


    }

    @Transactional
    public DeviceChannelModel updateChannel(DeviceChannelModel deviceChannelModel) {

        return this.channelRepo.save(deviceChannelModel);


    }

    @Transactional
    public void createChannel(List<DeviceChannelModel> channelModels) {
        this.channelRepo.saveAll(channelModels);

    }


    @Transactional
    public void deleteChannel(DeviceChannelModel channelModel) {


        this.ssrcManager.releaseSsrcByCode(channelModel.getChannelCode());

        this.channelRepo.delete(channelModel);

    }


    @Transactional
    public void deleteAll(Long deviceId) {

//        List<DeviceChannelModel> deviceChannelList = this.getDeviceChannelList(deviceId);
//        for (DeviceChannelModel deviceChannelModel : deviceChannelList) {
//            this.ssrcManager.releaseSsrcByCode(deviceChannelModel.getChannelCode());
//        }

        this.channelRepo.deleteAllByDeviceId(deviceId);
    }

    public Page<DeviceChannelModel> getChannelPageList(Integer pi, Integer ps, String name, Long tenantId) {
        return getChannelPageList(pi, ps, name, null, null, null, null,
                null, null, null, null, null, tenantId);
    }

    /**
     * 通道分页查询（多维筛选）。
     * deviceName / deviceCode 属于关联设备字段，先按条件查设备得到 deviceId 集合再下推过滤。
     */
    public Page<DeviceChannelModel> getChannelPageList(
            Integer pi, Integer ps, String name, String channelCode,
            String deviceName, String deviceCode, String manufacturer, String model,
            String status, String ptzType, String enablePull, String synced, Long tenantId) {
        PageRequest pageRequest = PageRequest.of(Math.max(pi - 1, 0), ps);

        // 关联设备筛选：先收集符合条件的设备主键
        final Set<Long> deviceIds;
        boolean needDeviceFilter = !StrUtil.isEmpty(deviceName) || !StrUtil.isEmpty(deviceCode);
        if (needDeviceFilter) {
            List<DeviceModel> devices = this.deviceRepo.findAllByTenantId(tenantId);
            deviceIds = devices.stream()
                    .filter(d -> StrUtil.isEmpty(deviceName)
                            || (StrUtil.isNotEmpty(d.getName()) && d.getName().contains(deviceName))
                            || (StrUtil.isNotEmpty(d.getDeviceName()) && d.getDeviceName().contains(deviceName)))
                    .filter(d -> StrUtil.isEmpty(deviceCode)
                            || (StrUtil.isNotEmpty(d.getDeviceId()) && d.getDeviceId().contains(deviceCode)))
                    .map(DeviceModel::getId)
                    .collect(java.util.stream.Collectors.toSet());
        } else {
            deviceIds = null;
        }

        Specification<DeviceChannelModel> specification = (Root<DeviceChannelModel> root, CriteriaQuery<?> query, CriteriaBuilder cb) -> {
            List<Predicate> predicatesList = new ArrayList<>();

            if (!StrUtil.isEmpty(name)) {
                predicatesList.add(cb.like(root.get("channelName"), "%" + name + "%"));
            }
            if (!StrUtil.isEmpty(channelCode)) {
                predicatesList.add(cb.like(root.get("channelCode"), "%" + channelCode + "%"));
            }
            if (!StrUtil.isEmpty(manufacturer)) {
                predicatesList.add(cb.like(root.get("manufacturer"), "%" + manufacturer + "%"));
            }
            if (!StrUtil.isEmpty(model)) {
                predicatesList.add(cb.like(root.get("model"), "%" + model + "%"));
            }
            if (tenantId != null) {
                predicatesList.add(cb.equal(root.get("tenantId"), tenantId));
            }
            if (needDeviceFilter) {
                // 空集合直接构造永假条件，避免 in () 语法错误
                if (deviceIds.isEmpty()) {
                    predicatesList.add(cb.disjunction());
                } else {
                    predicatesList.add(root.get("deviceId").in(deviceIds));
                }
            }
            if (!StrUtil.isEmpty(status)) {
                try {
                    predicatesList.add(cb.equal(root.get("status"), StatusEnum.valueOf(status)));
                } catch (IllegalArgumentException ignored) {
                    // 非法状态值忽略
                }
            }
            if (!StrUtil.isEmpty(ptzType)) {
                try {
                    predicatesList.add(cb.equal(root.get("ptzType"), Integer.valueOf(ptzType)));
                } catch (NumberFormatException ignored) {
                    // 非法数值忽略
                }
            }
            if (!StrUtil.isEmpty(enablePull)) {
                predicatesList.add(cb.equal(root.get("enablePull"), Boolean.valueOf(enablePull)));
            }
            if (!StrUtil.isEmpty(synced)) {
                if (Boolean.TRUE.equals(Boolean.valueOf(synced))) {
                    predicatesList.add(cb.isNotNull(root.get("syncTime")));
                } else {
                    predicatesList.add(cb.isNull(root.get("syncTime")));
                }
            }

            Predicate[] p = new Predicate[predicatesList.size()];
            query.where(predicatesList.toArray(p));
            query.orderBy(cb.desc(root.get("createdAt")));
            return query.getGroupRestriction();

        };
        return this.channelRepo.findAll(specification, pageRequest);

    }

    /**
     * 生成国标播放地址
     *
     * @param nodeModel
     * @return
     */
    public Map<String, List<String>> genAddr(NodeModel nodeModel, String ssrc) {
        Map<String, Object> tokenMap = new HashMap<>();
        tokenMap.put("type", "gb");
        String token = JwtUtils.createToken(tokenMap);
        Map<String, List<String>> map = new HashMap<>();
        String appStream = StrUtil.format("{}/{}", "rtp", ssrc);
        String host = StrUtil.format("{}:{}", nodeModel.getRemoteIp(), nodeModel.getHttpPort());
        String sslHost = StrUtil.format("{}:{}", nodeModel.getRemoteIp(), nodeModel.getHttpsPort());

        this.nodeService.addFmp4MediaSource(map, host, sslHost, appStream, token);
        this.nodeService.addRtmpMediaSource(map, host, sslHost, appStream, token);
        this.nodeService.addTsMediaSource(map, host, sslHost, appStream, token);
        this.nodeService.addHlsMediaSource(map, host, sslHost, appStream, token);

        return map;

    }


    public String genGBStream(String deviceCode, String channelCode) {
        return StrUtil.format("{}_{}", deviceCode, channelCode);
    }


    @Transactional
    public void updateChannelStatus(Long deviceId, StatusEnum statusEnum) {

        this.channelRepo.updateStatusByDevice(deviceId, statusEnum);

    }

    // 通过 channel code 发送send by

    public void sendByCode(String channelCode) {
        SsrcInfoBean ssrcInfoBean = this.ssrcManager.getSsrcByCode(channelCode);

        if (ObjectUtil.isNotEmpty(ssrcInfoBean)) {
            this.sipRequestSender.sendBye(ssrcInfoBean);
        }

    }


    public void inviteChannels(List<DeviceChannelModel> channelModels) {
        for (DeviceChannelModel channelModel : channelModels) {
            if (!channelModel.isEnablePull()) continue;
            ThreadUtil.execute(() -> {
                this.inviteChannel(channelModel);
            });
        }

    }


    // 发送invite 生成播放地址（后台自动点流/录像等入口使用，不等待流就绪）
    public Map<String, List<String>> inviteChannel(DeviceChannelModel channel) {
        return this.inviteChannel(channel, false);
    }

    /**
     * 发送 INVITE 生成播放地址。
     *
     * @param waitStreamReady 页面点播时传 true。RTP 是异步建立的（尤其对端是级联点播时
     *                        还要先重新点摄像头），必须等流真正到达 ZLM 再返回播放地址，
     *                        否则播放器第一次打开会拿不到流，第二次才正常。
     */
    public Map<String, List<String>> inviteChannel(DeviceChannelModel channel, boolean waitStreamReady) {

        if (channel.getStatus().equals(StatusEnum.offline)) {
            return null;
        }

        Optional<DeviceModel> device = this.deviceRepo.findById(channel.getDeviceId());
        if (device.isEmpty()) return null;

        if (!this.sipCacheService.isOnline(device.get().getDeviceId())) {
            return null;
        }

        String stream = this.genGBStream(device.get().getDeviceId(), channel.getChannelCode());

        //
        SsrcInfoBean ssrcByCode = this.ssrcManager.getSsrcByCode(channel.getChannelCode());

        if (ObjectUtil.isNotEmpty(ssrcByCode)) {
            log.debug("[国标点播] 复用已有 SSRC 会话: {}", ssrcByCode);

            Optional<NodeModel> node = this.nodeService.getNode(ssrcByCode.getNodeId());

            if (node.isPresent()) {
                if (waitStreamReady) {
                    this.waitStreamReady(node.get(), stream);
                }
                return this.genAddr(node.get(), stream);
            }
        }

        NodeModel node = this.loadBalanceService.executeBalance();



        if (ObjectUtil.isEmpty(node)) return null;

        DeviceBean deviceBean = new DeviceBean();
        BeanUtil.copyProperties(device.get(), deviceBean);


        ChannelBean channelBean = new ChannelBean();

        BeanUtil.copyProperties(channel, channelBean);



        deviceBean.setNodeHost(device.get().getNetType() == NetworkEnum.private_net ? node.getIp() : node.getRemoteIp());
        deviceBean.setNodePort(device.get().getNetType() == NetworkEnum.private_net ? node.getRtpPort() : node.getRemoteRtpPort());
        deviceBean.setNodeId(node.getId());

        SsrcInfoBean ssrcInfoBean = new SsrcInfoBean();
        ssrcInfoBean.setDeviceCode(device.get().getDeviceId());
        ssrcInfoBean.setChannelCode(channelBean.getChannelCode());
        ssrcInfoBean.setChannelId(channel.getId());
        ssrcInfoBean.setName(channel.getChannelName());
        ssrcInfoBean.setDeviceHost(device.get().getHost());
        ssrcInfoBean.setDevicePort(device.get().getPort());
        ssrcInfoBean.setNodeId(node.getId());
        ssrcInfoBean.setTenantId(device.get().getTenantId());
        ssrcInfoBean.setTransport(device.get().getTransport());
        ssrcInfoBean.setEnablePull(device.get().isEnablePull());
        ssrcInfoBean.setEnableMp4(device.get().isEnableMp4());
        ssrcInfoBean.setAutoClose(device.get().getAutoClose());
        log.debug("[国标点播] 新建点流会话: device={}, channelCode={}, nodeId={}",
                device.get().getDeviceId(), channel.getChannelCode(), node.getId());

        String playSsrc = this.ssrcManager.createPlaySsrc(ssrcInfoBean);
        ssrcInfoBean.setSsrc(playSsrc);

        // INVITE 发出后 RTP 是异步到达的，sendInvite 只是「已下发」，
        // 不代表对端已经把流送到 ZLM，这一点在级联点播（对端还要再点摄像头）时尤其明显。
        log.info("[国标点播] 发出摄像头 INVITE: deviceId={}, channelCode={}, ssrc={}, nodeId={}, target={}:{}",
                device.get().getDeviceId(), channel.getChannelCode(), playSsrc, node.getId(),
                deviceBean.getNodeHost(), deviceBean.getNodePort());
        this.sipRequestSender.sendInvite(deviceBean, channelBean, playSsrc);

        if (waitStreamReady) {
            this.waitStreamReady(node, stream);
        }
        return this.genAddr(node, stream);
    }

    /**
     * 有界等待 RTP 流真正出现在 ZLM 上，避免「播放器拿到播放地址但流还没到」。
     *
     * <p>历史上页面第一次点播经常无画面、第二次才有：第一次发完 INVITE 就立即返回
     * rtp/{deviceId}_{channelCode} 播放地址，此时下级/摄像头还在异步点流；
     * 第二次由于 SSRC 会话已存在，不再发 INVITE，而 RTP 已经通了，所以正常。
     * 这里只对页面点播入口启用等待（约 15 秒上限），后台自动点流/录像入口保持原行为。</p>
     */
    private void waitStreamReady(NodeModel node, String stream) {
        for (int i = 0; i < INVITE_WAIT_STREAM_TIMES; i++) {
            try {
                List<StreamInfoBean> media = this.zlmApiService.getMediaList("rtmp", "rtp", stream, node);
                if (media != null && !media.isEmpty()) {
                    log.info("[国标点播] RTP 流已就绪: nodeId={}, app=rtp, stream={}", node.getId(), stream);
                    return;
                }
                Thread.sleep(INVITE_WAIT_STREAM_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.debug("[国标点播] 查询 RTP 流状态失败，继续等待: {}", e.getMessage());
            }
        }
        log.warn("[国标点播] 等待 RTP 流超时（{}ms）: nodeId={}, stream={}，仍返回播放地址由播放器重试",
                INVITE_WAIT_STREAM_TIMES * INVITE_WAIT_STREAM_INTERVAL_MS, node.getId(), stream);
    }
}
