package org.sugar.media.service.gb;

import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.sugar.media.beans.gb.GbChannelSourceInfo;
import org.sugar.media.beans.hooks.zlm.StreamInfoBean;
import org.sugar.media.enums.AppEnum;
import org.sugar.media.enums.GbChannelSourceTypeEnum;
import org.sugar.media.enums.StatusEnum;
import org.sugar.media.model.gb.DeviceChannelModel;
import org.sugar.media.model.gb.DeviceModel;
import org.sugar.media.model.node.NodeModel;
import org.sugar.media.model.stream.StreamPullModel;
import org.sugar.media.model.stream.StreamPushModel;
import org.sugar.media.repository.gb.ChannelRepo;
import org.sugar.media.repository.gb.DeviceRepo;
import org.sugar.media.repository.stream.StreamPullRepo;
import org.sugar.media.repository.stream.StreamPushRepo;
import org.sugar.media.service.node.NodeService;
import org.sugar.media.service.node.ZlmNodeService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 统一通道解析服务。
 *
 * 把 GB28181 RTP / Proxy / Live 三种来源的差异封装在这里，
 * 级联模块其余部分只依赖 sourceType + sourceId 与 {@link GbChannelSourceInfo}，
 * 不直接访问三张来源业务表，也不复制它们的原始数据。
 */
@Slf4j
@Service
public class GbChannelSourceService {

    @Resource
    private ChannelRepo channelRepo;
    @Resource
    private DeviceRepo deviceRepo;
    @Resource
    private StreamPullRepo streamPullRepo;
    @Resource
    private StreamPushRepo streamPushRepo;
    @Resource
    private NodeService nodeService;
    @Resource
    private ZlmNodeService zlmNodeService;

    /**
     * 根据来源类型和来源记录 ID 解析通道，并校验租户归属。
     */
    public Optional<GbChannelSourceInfo> getChannel(GbChannelSourceTypeEnum sourceType, Long sourceId, Long tenantId) {
        if (sourceType == null || sourceId == null || tenantId == null) {
            return Optional.empty();
        }
        return switch (sourceType) {
            case GB -> getGbChannel(sourceId, tenantId);
            case PROXY -> getProxyChannel(sourceId, tenantId);
            case LIVE -> getLiveChannel(sourceId, tenantId);
        };
    }

    /**
     * 查询当前租户下三种来源的全部通道，供未共享列表使用。
     */
    public List<GbChannelSourceInfo> listChannels(Long tenantId) {
        List<GbChannelSourceInfo> result = new ArrayList<>();
        if (tenantId == null) {
            return result;
        }
        for (DeviceChannelModel m : channelRepo.findByTenantId(tenantId)) {
            result.add(toGbInfo(m, Map.of()));
        }
        for (StreamPullModel m : streamPullRepo.findByTenantId(tenantId)) {
            result.add(toProxyInfo(m, null));
        }
        for (StreamPushModel m : streamPushRepo.findAllByTenantId(tenantId)) {
            result.add(toLiveInfo(m, null));
        }
        return result;
    }

    /**
     * 批量解析在线状态（避免逐条调用 ZLM API）。
     */
    public void fillOnlineStatus(List<GbChannelSourceInfo> infos, Long tenantId) {
        if (infos == null || infos.isEmpty()) {
            return;
        }
        // GB 通道状态在业务表已有（目录上报的 status），不参与 ZLM 流匹配
        List<StreamInfoBean> mediaList = zlmNodeService.getMediaListAll();

        for (GbChannelSourceInfo info : infos) {
            if (info.getSourceType() == GbChannelSourceTypeEnum.GB) {
                // toGbInfo 已按 status 填好
                continue;
            }
            if (info.getSourceType() == GbChannelSourceTypeEnum.PROXY
                    || info.getSourceType() == GbChannelSourceTypeEnum.LIVE) {
                // Proxy / Live：媒体服务器上存在同一路流即判在线。
                // 按 app+stream 独立字段比对，nodeId 任一侧为空时忽略节点约束，避免
                // 旧数据 nodeId 为 null 时拼接 key 变成 "appstreamnull" 永远匹配不上。
                boolean online = mediaList.stream().anyMatch(s ->
                        StrUtil.equals(s.getApp(), info.getApp())
                                && StrUtil.equals(s.getStream(), info.getStream())
                                && (info.getNodeId() == null || s.getNodeId() == null
                                    || java.util.Objects.equals(s.getNodeId(), info.getNodeId()))
                );
                info.setOnlineStatus(online ? "ONLINE" : "OFFLINE");
            }
        }
    }

    // ==================== GB28181 RTP ====================

    private Optional<GbChannelSourceInfo> getGbChannel(Long id, Long tenantId) {
        Optional<DeviceChannelModel> optional = channelRepo.findById(id);
        if (optional.isEmpty() || !tenantId.equals(optional.get().getTenantId())) {
            return Optional.empty();
        }
        return Optional.of(toGbInfo(optional.get(), Map.of()));
    }

    private GbChannelSourceInfo toGbInfo(DeviceChannelModel m, Map<String, StreamInfoBean> mediaMap) {
        GbChannelSourceInfo info = new GbChannelSourceInfo();
        info.setSourceType(GbChannelSourceTypeEnum.GB);
        info.setSourceTypeLabel(GbChannelSourceTypeEnum.GB.label());
        info.setSourceId(m.getId());
        info.setChannelName(m.getChannelName());
        info.setChannelCode(m.getChannelCode());
        info.setManufacturer(m.getManufacturer());
        info.setModel(m.getModel());
        info.setOwner(m.getOwner());
        info.setCivilCode(m.getCivilCode());
        info.setAddress(m.getAddress());
        info.setLng(m.getLng());
        info.setLat(m.getLat());
        info.setCreatedAt(m.getCreatedAt());
        info.setApp(AppEnum.rtp.name());
        info.setOnlineStatus(m.getStatus() == StatusEnum.online ? "ONLINE" : "OFFLINE");

        Optional<DeviceModel> device = deviceRepo.findById(m.getDeviceId());
        device.ifPresent(d -> {
            info.setDeviceName(StrUtil.isNotBlank(d.getDeviceName()) ? d.getDeviceName() : d.getName());
            info.setDeviceCode(d.getDeviceId());
            info.setManufacturer(StrUtil.blankToDefault(info.getManufacturer(), d.getManufacturer()));
            info.setModel(StrUtil.blankToDefault(info.getModel(), d.getModel()));
        });

        // 国标流：设备编号 + 通道编号
        info.setStream(StrUtil.format("{}_{}", info.getDeviceCode(), info.getChannelCode()));
        return info;
    }

    // ==================== Proxy ====================

    private Optional<GbChannelSourceInfo> getProxyChannel(Long id, Long tenantId) {
        Optional<StreamPullModel> optional = streamPullRepo.findById(id);
        if (optional.isEmpty() || !tenantId.equals(optional.get().getTenantId())) {
            return Optional.empty();
        }
        return Optional.of(toProxyInfo(optional.get(), null));
    }

    private GbChannelSourceInfo toProxyInfo(StreamPullModel m, Map<String, StreamInfoBean> mediaMap) {
        GbChannelSourceInfo info = new GbChannelSourceInfo();
        info.setSourceType(GbChannelSourceTypeEnum.PROXY);
        info.setSourceTypeLabel(GbChannelSourceTypeEnum.PROXY.label());
        info.setSourceId(m.getId());
        info.setChannelName(m.getName());
        info.setChannelCode(StrUtil.format("{}/{}", m.getApp(), m.getStream()));
        info.setApp(m.getApp());
        info.setStream(m.getStream());
        info.setNodeId(m.getNodeId());
        info.setCreatedAt(m.getCreatedAt());
        info.setOnlineStatus("OFFLINE");
        info.setMediaServer(resolveNodeName(m.getNodeId()));
        return info;
    }

    // ==================== Live ====================

    private Optional<GbChannelSourceInfo> getLiveChannel(Long id, Long tenantId) {
        Optional<StreamPushModel> optional = streamPushRepo.findById(id);
        if (optional.isEmpty() || !tenantId.equals(optional.get().getTenantId())) {
            return Optional.empty();
        }
        return Optional.of(toLiveInfo(optional.get(), null));
    }

    private GbChannelSourceInfo toLiveInfo(StreamPushModel m, Map<String, StreamInfoBean> mediaMap) {
        GbChannelSourceInfo info = new GbChannelSourceInfo();
        info.setSourceType(GbChannelSourceTypeEnum.LIVE);
        info.setSourceTypeLabel(GbChannelSourceTypeEnum.LIVE.label());
        info.setSourceId(m.getId());
        info.setChannelName(m.getName());
        info.setChannelCode(StrUtil.format("{}/{}", m.getApp(), m.getStream()));
        info.setApp(m.getApp());
        info.setStream(m.getStream());
        info.setNodeId(m.getNodeId());
        info.setCreatedAt(m.getCreatedAt());
        info.setOnlineStatus("OFFLINE");
        info.setMediaServer(resolveNodeName(m.getNodeId()));
        return info;
    }

    // ==================== helpers ====================

    private String resolveNodeName(Long nodeId) {
        if (nodeId == null) {
            return "";
        }
        try {
            Optional<NodeModel> node = nodeService.getNode(nodeId);
            if (node.isPresent()) {
                return StrUtil.blankToDefault(node.get().getName(), node.get().getRemoteIp());
            }
        } catch (Exception ignored) {
            // 节点查询失败不影响列表
        }
        return "";
    }
}
