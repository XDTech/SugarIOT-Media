package org.sugar.media.controller.gb;

import cn.hutool.core.bean.BeanUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.sugar.media.beans.ResponseBean;
import org.sugar.media.beans.gb.GbBatchResultBean;
import org.sugar.media.beans.gb.GbChannelSourceInfo;
import org.sugar.media.beans.gb.GbPlatformChannelBean;
import org.sugar.media.enums.GbChannelSourceTypeEnum;
import org.sugar.media.enums.StatusEnum;
import org.sugar.media.model.gb.GbPlatformChannelModel;
import org.sugar.media.security.UserSecurity;
import org.sugar.media.service.gb.GbChannelSourceService;
import org.sugar.media.service.gb.GbPlatformChannelService;
import org.sugar.media.utils.BeanConverterUtil;
import org.sugar.media.validation.gb.GbPlatformChannelVal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * (GbPlatformChannel)表控制层
 *
 * @author Tobin
 * @since 2026-09-13 12:24:56
 */
@Slf4j
@RestController
@RequestMapping("/gb/platform/channel")
@Validated
public class GbPlatformChannelController {

    @Resource
    private GbPlatformChannelService gbPlatformChannelService;
    @Resource
    private GbChannelSourceService gbChannelSourceService;
    @Resource
    private UserSecurity userSecurity;
    @Resource
    private org.sugar.media.sipclient.GbPlatformCatalogPush gbPlatformCatalogPush;

    // ==================== 未共享通道 ====================

    /**
     * 未共享通道列表（三来源聚合）。
     */
    @GetMapping("/unshared/page/list")
    public ResponseEntity<?> getUnsharedPageList(
            @RequestParam Integer pi,
            @RequestParam Integer ps,
            @RequestParam Long platformId,
            @RequestParam(required = false) String sourceType,
            @RequestParam(required = false) String deviceName,
            @RequestParam(required = false) String channelName,
            @RequestParam(required = false) String channelCode,
            @RequestParam(required = false) String onlineStatus) {

        Long tenantId = userSecurity.getCurrentTenantId();
        Page<GbChannelSourceInfo> page = gbPlatformChannelService.getUnsharedPageList(
                pi, ps, platformId, tenantId, sourceType, deviceName, channelName, channelCode, onlineStatus);
        return ResponseEntity.ok(ResponseBean.success(page.getTotalElements(), page.getContent()));
    }

    // ==================== 已共享通道 ====================

    /**
     * 已共享通道分页查询。
     */
    @GetMapping("/page/list")
    public ResponseEntity<?> getGbPlatformChannelPageList(
            @RequestParam Integer pi,
            @RequestParam Integer ps,
            @RequestParam(required = false) Long platformId,
            @RequestParam(required = false) String sourceType,
            @RequestParam(required = false) String channelName,
            @RequestParam(required = false) String channelCode,
            @RequestParam(required = false) String enabled,
            @RequestParam(required = false) String pushStatus) {

        Long tenantId = userSecurity.getCurrentTenantId();
        if (platformId == null) {
            return ResponseEntity.ok(ResponseBean.success(0L, List.of()));
        }

        Page<GbPlatformChannelModel> page = gbPlatformChannelService.getSharedPageList(
                pi, ps, platformId, tenantId, sourceType, channelName, channelCode, enabled, pushStatus);

        List<GbPlatformChannelBean> beans = toBeans(page.getContent());
        return ResponseEntity.ok(ResponseBean.success(page.getTotalElements(), beans));
    }

    /**
     * 共享通道详情（含本地通道只读信息与运行状态）。
     */
    @GetMapping("/{id}/detail")
    public ResponseEntity<?> getGbPlatformChannelDetail(@PathVariable("id") Long id) {
        Long tenantId = userSecurity.getCurrentTenantId();
        Optional<GbPlatformChannelModel> optional = gbPlatformChannelService.getGbPlatformChannel(id);
        if (optional.isEmpty() || !tenantId.equals(optional.get().getTenantId())) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }
        GbPlatformChannelBean bean = toBean(optional.get());
        fillLocalInfo(bean, optional.get());
        // 单条同样按媒体列表解析在线状态，避免 LIVE/PROXY 始终是初始的 OFFLINE
        if (bean.getSourceType() != null && bean.getSourceId() != null) {
            gbChannelSourceService.getChannel(bean.getSourceType(), bean.getSourceId(), tenantId)
                    .ifPresent(info -> {
                        List<GbChannelSourceInfo> one = List.of(info);
                        gbChannelSourceService.fillOnlineStatus(one, tenantId);
                        bean.setOnlineStatus(info.getOnlineStatus());
                    });
        }
        return ResponseEntity.ok(ResponseBean.success(bean));
    }

    /**
     * 通过主键查询单条数据。
     */
    @GetMapping("/{id}")
    public ResponseEntity<?> getGbPlatformChannel(@PathVariable("id") Long id) {
        Optional<GbPlatformChannelModel> optional = gbPlatformChannelService.getGbPlatformChannel(id);
        if (optional.isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }
        return ResponseEntity.ok(ResponseBean.success(toBean(optional.get())));
    }

    // ==================== 共享操作 ====================

    /**
     * 批量共享（兼容单条：items 传一个即可）。逐条校验，返回成功/失败明细。
     */
    @PostMapping("/share")
    public ResponseEntity<?> shareChannels(@RequestBody ShareBatchRequest request) {
        Long tenantId = userSecurity.getCurrentTenantId();
        if (request == null || request.getPlatformId() == null) {
            return ResponseEntity.ok(ResponseBean.fail("请选择上级平台"));
        }
        List<GbPlatformChannelModel> items = new ArrayList<>();
        if (request.getItems() != null) {
            for (GbPlatformChannelVal val : request.getItems()) {
                GbPlatformChannelModel model = new GbPlatformChannelModel();
                BeanUtil.copyProperties(val, model);
                items.add(model);
            }
        }
        GbBatchResultBean result = gbPlatformChannelService.shareChannels(
                request.getPlatformId(), tenantId, items);
        return ResponseEntity.ok(ResponseBean.success(result));
    }

    /**
     * 按筛选条件批量共享：服务端按条件查询未共享通道后逐条共享。
     */
    @PostMapping("/share/filter")
    public ResponseEntity<?> shareByFilter(@RequestBody ShareFilterRequest request) {
        Long tenantId = userSecurity.getCurrentTenantId();
        if (request == null || request.getPlatformId() == null) {
            return ResponseEntity.ok(ResponseBean.fail("请选择上级平台"));
        }
        Page<GbChannelSourceInfo> page = gbPlatformChannelService.getUnsharedPageList(
                1, 100000, request.getPlatformId(), tenantId,
                request.getSourceType(), request.getDeviceName(), request.getChannelName(),
                request.getChannelCode(), request.getOnlineStatus());

        List<GbPlatformChannelModel> items = new ArrayList<>();
        for (GbChannelSourceInfo info : page.getContent()) {
            GbPlatformChannelModel model = new GbPlatformChannelModel();
            model.setSourceType(info.getSourceType());
            model.setSourceId(info.getSourceId());
            model.setChannelCode(info.getChannelCode());
            model.setChannelName(info.getChannelName());
            model.setManufacturer(info.getManufacturer());
            model.setModel(info.getModel());
            model.setOwner(info.getOwner());
            model.setCivilCode(info.getCivilCode());
            model.setAddress(info.getAddress());
            model.setLng(info.getLng());
            model.setLat(info.getLat());
            model.setEnabled(true);
            items.add(model);
        }
        GbBatchResultBean result = gbPlatformChannelService.shareChannels(
                request.getPlatformId(), tenantId, items);
        return ResponseEntity.ok(ResponseBean.success(result));
    }

    /**
     * 新增共享（保留旧接口，前端可直接用）。
     */
    @PostMapping
    public ResponseEntity<?> createGbPlatformChannel(
            @RequestBody @Validated(GbPlatformChannelVal.Create.class) GbPlatformChannelVal val) {
        Long tenantId = userSecurity.getCurrentTenantId();
        GbPlatformChannelModel model = new GbPlatformChannelModel();
        BeanUtil.copyProperties(val, model);
        if (model.getSourceType() == null) {
            model.setSourceType(GbChannelSourceTypeEnum.GB);
        }
        GbBatchResultBean result = gbPlatformChannelService.shareChannels(
                val.getPlatformId(), tenantId, List.of(model));
        if (result.getFail() > 0) {
            return ResponseEntity.ok(ResponseBean.fail(
                    result.getFailures().get(0).getReason()));
        }
        GbPlatformChannelModel saved = gbPlatformChannelRepoFind(result, val);
        return ResponseEntity.ok(ResponseBean.success(saved == null ? new HashMap<>() : toBean(saved)));
    }

    /**
     * 编辑共享信息。
     */
    @PutMapping
    public ResponseEntity<?> updateGbPlatformChannel(
            @RequestBody @Validated(GbPlatformChannelVal.Update.class) GbPlatformChannelVal val) {
        Long tenantId = userSecurity.getCurrentTenantId();
        GbPlatformChannelModel model = new GbPlatformChannelModel();
        BeanUtil.copyProperties(val, model);
        try {
            GbPlatformChannelModel saved = gbPlatformChannelService.updateShareInfo(model, tenantId);
            if (saved == null) {
                return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
            }
            return ResponseEntity.ok(ResponseBean.success(toBean(saved)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.ok(ResponseBean.fail(e.getMessage()));
        }
    }

    /**
     * 删除共享（取消共享，会处理目录删除通知）。
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteGbPlatformChannelById(@PathVariable("id") Long id) {
        gbPlatformChannelService.cancelShare(id, userSecurity.getCurrentTenantId());
        return ResponseEntity.ok(ResponseBean.success());
    }

    /**
     * 批量取消共享。
     */
    @PostMapping("/cancel/batch")
    public ResponseEntity<?> cancelShareBatch(@RequestBody IdListRequest request) {
        GbBatchResultBean result = gbPlatformChannelService.cancelShareBatch(
                request == null ? List.of() : request.getIds(), userSecurity.getCurrentTenantId());
        return ResponseEntity.ok(ResponseBean.success(result));
    }

    /**
     * 启用 / 停用共享。
     */
    @PostMapping("/{id}/enabled")
    public ResponseEntity<?> setEnabled(@PathVariable("id") Long id,
                                        @RequestParam Boolean enabled) {
        gbPlatformChannelService.setEnabled(id, userSecurity.getCurrentTenantId(),
                Boolean.TRUE.equals(enabled));
        return ResponseEntity.ok(ResponseBean.success());
    }

    /**
     * 批量重新推送目录。
     */
    @PostMapping("/push/batch")
    public ResponseEntity<?> repushCatalog(@RequestBody IdListRequest request) {
        GbBatchResultBean result = gbPlatformChannelService.repushCatalog(
                request == null ? List.of() : request.getIds(), userSecurity.getCurrentTenantId());
        return ResponseEntity.ok(ResponseBean.success(result));
    }

    /**
     * 上级平台重连后补发待推送目录（供内部/前端调用）。
     */
    @PostMapping("/resync/{platformId}")
    public ResponseEntity<?> resyncPending(@PathVariable("platformId") Long platformId) {
        gbPlatformCatalogPush.resyncPending(platformId);
        return ResponseEntity.ok(ResponseBean.success());
    }

    // ==================== 请求对象 ====================

    public static class ShareBatchRequest {
        private Long platformId;
        private List<GbPlatformChannelVal> items;

        public Long getPlatformId() {
            return platformId;
        }

        public void setPlatformId(Long platformId) {
            this.platformId = platformId;
        }

        public List<GbPlatformChannelVal> getItems() {
            return items;
        }

        public void setItems(List<GbPlatformChannelVal> items) {
            this.items = items;
        }
    }

    public static class ShareFilterRequest {
        private Long platformId;
        private String sourceType;
        private String deviceName;
        private String channelName;
        private String channelCode;
        private String onlineStatus;

        public Long getPlatformId() {
            return platformId;
        }

        public void setPlatformId(Long platformId) {
            this.platformId = platformId;
        }

        public String getSourceType() {
            return sourceType;
        }

        public void setSourceType(String sourceType) {
            this.sourceType = sourceType;
        }

        public String getDeviceName() {
            return deviceName;
        }

        public void setDeviceName(String deviceName) {
            this.deviceName = deviceName;
        }

        public String getChannelName() {
            return channelName;
        }

        public void setChannelName(String channelName) {
            this.channelName = channelName;
        }

        public String getChannelCode() {
            return channelCode;
        }

        public void setChannelCode(String channelCode) {
            this.channelCode = channelCode;
        }

        public String getOnlineStatus() {
            return onlineStatus;
        }

        public void setOnlineStatus(String onlineStatus) {
            this.onlineStatus = onlineStatus;
        }
    }

    public static class IdListRequest {
        private List<Long> ids;

        public List<Long> getIds() {
            return ids;
        }

        public void setIds(List<Long> ids) {
            this.ids = ids;
        }
    }

    // ==================== helpers ====================

    private GbPlatformChannelModel gbPlatformChannelRepoFind(GbBatchResultBean result, GbPlatformChannelVal val) {
        // 单条创建后按来源回查，拿到数据库生成的主键
        Long tenantId = userSecurity.getCurrentTenantId();
        Optional<GbPlatformChannelModel> optional = gbPlatformChannelService
                .getGbPlatformChannelBySource(val.getPlatformId(), tenantId, val.getSourceType(), val.getSourceId());
        return optional.orElse(null);
    }

    private List<GbPlatformChannelBean> toBeans(List<GbPlatformChannelModel> models) {
        List<GbPlatformChannelBean> beans = new ArrayList<>();
        for (GbPlatformChannelModel m : models) {
            GbPlatformChannelBean bean = toBean(m);
            fillLocalInfo(bean, m);
            beans.add(bean);
        }
        // 在线状态需要在拿到全部本地通道后批量解析（内部会查一次 ZLM 媒体列表），
        // 避免逐条调用 getMediaListAll 造成 N 次 ZLM 请求；toLiveInfo/toProxyInfo 初始值为 OFFLINE。
        List<GbChannelSourceInfo> infos = new ArrayList<>();
        for (GbPlatformChannelBean bean : beans) {
            if (bean.getSourceType() == null || bean.getSourceId() == null) {
                continue;
            }
            Optional<GbChannelSourceInfo> source = gbChannelSourceService.getChannel(
                    bean.getSourceType(), bean.getSourceId(), bean.getTenantId());
            source.ifPresent(infos::add);
        }
        gbChannelSourceService.fillOnlineStatus(infos,
                beans.isEmpty() ? null : beans.get(0).getTenantId());
        Map<String, String> onlineMap = new HashMap<>();
        for (GbChannelSourceInfo info : infos) {
            onlineMap.put(sourceKey(info.getSourceType(), info.getSourceId()), info.getOnlineStatus());
        }
        for (GbPlatformChannelBean bean : beans) {
            if (bean.getSourceType() == null || bean.getSourceId() == null) {
                continue;
            }
            String status = onlineMap.get(sourceKey(bean.getSourceType(), bean.getSourceId()));
            if (status != null) {
                bean.setOnlineStatus(status);
            }
        }
        return beans;
    }

    private String sourceKey(GbChannelSourceTypeEnum type, Long sourceId) {
        return type.name() + ":" + sourceId;
    }

    private GbPlatformChannelBean toBean(GbPlatformChannelModel model) {
        GbPlatformChannelBean bean = new GbPlatformChannelBean();
        BeanUtil.copyProperties(model, bean);
        if (model.getSourceType() != null) {
            bean.setSourceTypeLabel(model.getSourceType().label());
        }
        return bean;
    }

    private void fillLocalInfo(GbPlatformChannelBean bean, GbPlatformChannelModel model) {
        if (model.getSourceType() == null || model.getSourceId() == null) {
            return;
        }
        Optional<GbChannelSourceInfo> source = gbChannelSourceService.getChannel(
                model.getSourceType(), model.getSourceId(), model.getTenantId());
        source.ifPresent(info -> {
            bean.setLocalChannelName(info.getChannelName());
            bean.setLocalChannelCode(info.getChannelCode());
            bean.setLocalDeviceName(info.getDeviceName());
            bean.setDeviceName(info.getDeviceName());
            bean.setDeviceCode(info.getDeviceCode());
            bean.setMediaServer(info.getMediaServer());
            bean.setOnlineStatus(info.getOnlineStatus());
            bean.setApp(info.getApp());
            bean.setStream(info.getStream());
        });
    }
}
