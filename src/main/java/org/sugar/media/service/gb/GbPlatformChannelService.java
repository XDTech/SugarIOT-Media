package org.sugar.media.service.gb;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.sugar.media.beans.gb.GbBatchResultBean;
import org.sugar.media.beans.gb.GbChannelSourceInfo;
import org.sugar.media.enums.GbChannelSourceTypeEnum;
import org.sugar.media.enums.GbPlatformChannelPushEvent;
import org.sugar.media.enums.GbPushStatusEnum;
import org.sugar.media.model.gb.GbPlatformChannelModel;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.repository.gb.GbPlatformChannelRepo;
import org.sugar.media.repository.gb.GbPlatformRepo;
import org.sugar.media.sipclient.GbPlatformCatalogPush;
import org.sugar.media.sipclient.GbPlatformManager;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * (GbPlatformChannel)服务
 *
 * @author Tobin
 * @since 2026-09-13 12:24:56
 */
@Slf4j
@Service
public class GbPlatformChannelService {

    @Resource
    private GbPlatformChannelRepo gbPlatformChannelRepo;
    @Resource
    private GbPlatformRepo gbPlatformRepo;
    @Resource
    private GbChannelSourceService gbChannelSourceService;
    @Resource
    private GbPlatformCatalogPush gbPlatformCatalogPush;
    @Resource
    private GbPlatformManager gbPlatformManager;
    @Resource
    private GbChannelShareLogService gbChannelShareLogService;

    // ==================== 基础 CRUD ====================

    @Transactional
    public GbPlatformChannelModel createGbPlatformChannel(GbPlatformChannelModel model) {
        return this.gbPlatformChannelRepo.save(model);
    }

    @Transactional
    public GbPlatformChannelModel updateGbPlatformChannel(GbPlatformChannelModel model) {
        return this.gbPlatformChannelRepo.save(model);
    }

    @Transactional
    public void deleteGbPlatformChannel(Long id) {
        this.gbPlatformChannelRepo.deleteById(id);
    }

    public Optional<GbPlatformChannelModel> getGbPlatformChannel(Long id) {
        return this.gbPlatformChannelRepo.findById(id);
    }

    /** 按来源定位共享关系（单条创建后回查主键用） */
    public Optional<GbPlatformChannelModel> getGbPlatformChannelBySource(
            Long platformId, Long tenantId, GbChannelSourceTypeEnum sourceType, Long sourceId) {
        if (sourceType == null || sourceId == null) {
            return Optional.empty();
        }
        return this.gbPlatformChannelRepo.findByTenantIdAndPlatformIdAndSourceTypeAndSourceId(
                tenantId, platformId, sourceType, sourceId);
    }

    // ==================== 未共享通道（三来源聚合） ====================

    /**
     * 查询当前租户下尚未共享给指定平台的通道，三种来源统一返回。
     */
    public Page<GbChannelSourceInfo> getUnsharedPageList(
            Integer pi, Integer ps, Long platformId, Long tenantId,
            String sourceType, String deviceName, String channelName,
            String channelCode, String onlineStatus) {

        List<GbChannelSourceInfo> all = gbChannelSourceService.listChannels(tenantId);
        gbChannelSourceService.fillOnlineStatus(all, tenantId);

        // 已共享给该平台的来源集合（sourceType + sourceId）
        // 注意：DELETING 是「已取消、待补发目录删除」的中间态，界面上应视为未共享，
        // 让用户取消后通道立即回到未共享列表；后台仍保留记录用于重连补发。
        Set<String> sharedKeys = new HashSet<>();
        for (GbPlatformChannelModel c : gbPlatformChannelRepo.findByPlatformIdAndTenantId(platformId, tenantId)) {
            if (c.getPushStatus() == GbPushStatusEnum.DELETING) {
                continue;
            }
            if (c.getSourceType() != null && c.getSourceId() != null) {
                sharedKeys.add(sourceKey(c.getSourceType(), c.getSourceId()));
            } else if (c.getMediaId() != null) {
                // 兼容历史数据：mediaId 按 GB 来源处理
                sharedKeys.add(sourceKey(GbChannelSourceTypeEnum.GB, c.getMediaId()));
            }
        }

        String st = StrUtil.isBlank(sourceType) ? null : sourceType.trim().toUpperCase();
        List<GbChannelSourceInfo> filtered = all.stream()
                .filter(info -> !sharedKeys.contains(sourceKey(info.getSourceType(), info.getSourceId())))
                .filter(info -> st == null || info.getSourceType().name().equals(st))
                .filter(info -> StrUtil.isBlank(deviceName)
                        || containsIgnoreCase(info.getDeviceName(), deviceName)
                        || containsIgnoreCase(info.getChannelName(), deviceName))
                .filter(info -> StrUtil.isBlank(channelName) || containsIgnoreCase(info.getChannelName(), channelName))
                .filter(info -> StrUtil.isBlank(channelCode)
                        || containsIgnoreCase(info.getChannelCode(), channelCode)
                        || (info.getStream() != null && info.getStream().toLowerCase().contains(channelCode.toLowerCase())))
                .filter(info -> StrUtil.isBlank(onlineStatus) || info.getOnlineStatus().equalsIgnoreCase(onlineStatus))
                .sorted(Comparator.comparing(info -> info.getSourceType().name()))
                .collect(Collectors.toList());

        return pageList(filtered, pi, ps);
    }

    // ==================== 已共享通道 ====================

    public Page<GbPlatformChannelModel> getSharedPageList(
            Integer pi, Integer ps, Long platformId, Long tenantId,
            String sourceType, String channelName, String channelCode,
            String enabled, String pushStatus) {

        Specification<GbPlatformChannelModel> spec = (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("platformId"), platformId));
            predicates.add(cb.equal(root.get("tenantId"), tenantId));
            if (StrUtil.isNotBlank(sourceType)) {
                predicates.add(cb.equal(root.get("sourceType"),
                        GbChannelSourceTypeEnum.valueOf(sourceType.trim().toUpperCase())));
            }
            if (StrUtil.isNotBlank(channelName)) {
                predicates.add(cb.like(root.get("channelName"), "%" + channelName + "%"));
            }
            if (StrUtil.isNotBlank(channelCode)) {
                predicates.add(cb.like(root.get("channelCode"), "%" + channelCode + "%"));
            }
            if (StrUtil.isNotBlank(enabled)) {
                predicates.add(cb.equal(root.get("enabled"), Boolean.valueOf(enabled)));
            }
            if (StrUtil.isNotBlank(pushStatus)) {
                predicates.add(cb.equal(root.get("pushStatus"),
                        GbPushStatusEnum.valueOf(pushStatus.trim().toUpperCase())));
            } else {
                // 默认隐藏「已取消、待补发目录删除」的记录：用户取消后不应继续显示在已共享列表。
                // 记录仍保留在库中，上级平台重连补发 DEL 成功后由 resyncPending 物理删除。
                predicates.add(cb.notEqual(root.get("pushStatus"), GbPushStatusEnum.DELETING));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };

        return gbPlatformChannelRepo.findAll(spec, PageRequest.of(Math.max(pi - 1, 0), ps));
    }

    // ==================== 共享操作 ====================

    /**
     * 批量共享：逐条校验，单条失败不影响其他，返回成功/失败明细。
     */
    @Transactional
    public GbBatchResultBean shareChannels(Long platformId, Long tenantId,
                                           List<GbPlatformChannelModel> items) {
        GbBatchResultBean result = new GbBatchResultBean();
        if (items == null || items.isEmpty()) {
            return result;
        }

        GbPlatformModel platform = gbPlatformRepo.findById(platformId).orElse(null);
        if (platform == null) {
            for (GbPlatformChannelModel item : items) {
                result.addFail(itemSourceType(item), item.getSourceId(),
                        item.getChannelName(), "上级平台不存在");
            }
            return result;
        }

        List<GbPlatformChannelModel> toPush = new ArrayList<>();
        for (GbPlatformChannelModel item : items) {
            String type = itemSourceType(item);
            String name = item.getChannelName();
            try {
                // 1. 来源真实存在 + 租户归属
                Optional<GbChannelSourceInfo> source = gbChannelSourceService.getChannel(
                        item.getSourceType(), item.getSourceId(), tenantId);
                if (source.isEmpty()) {
                    result.addFail(type, item.getSourceId(), name, "本地通道不存在或不属于当前租户");
                    continue;
                }
                GbChannelSourceInfo info = source.get();

                // 2. 不能重复共享；若命中「已取消待补发删除」的旧记录，先清理再重新共享
                Optional<GbPlatformChannelModel> exists =
                        gbPlatformChannelRepo.findByTenantIdAndPlatformIdAndSourceTypeAndSourceId(
                                tenantId, platformId, item.getSourceType(), item.getSourceId());
                if (exists.isPresent()) {
                    if (exists.get().getPushStatus() == GbPushStatusEnum.DELETING) {
                        gbPlatformChannelRepo.delete(exists.get());
                    } else {
                        result.addFail(type, item.getSourceId(), name, "该通道已共享给此平台");
                        continue;
                    }
                }

                // 3. 目录信息：优先用户填写，否则从本地档案带出
                GbPlatformChannelModel model = new GbPlatformChannelModel();
                model.setTenantId(tenantId);
                model.setPlatformId(platformId);
                model.setSourceType(item.getSourceType());
                model.setSourceId(item.getSourceId());
                // 兼容旧字段
                model.setApp(item.getSourceType().toAppEnum());
                model.setMediaId(item.getSourceId());
                model.setDeviceId(info.getDeviceCode());

                String code = StrUtil.isNotBlank(item.getChannelCode())
                        ? item.getChannelCode() : info.getChannelCode();
                if (StrUtil.isBlank(code)) {
                    result.addFail(type, item.getSourceId(), name, "缺少上级通道国标编号，请手动填写");
                    continue;
                }
                // 4. 编号唯一：同一上级平台下跨租户也不能重复。
                //    INVITE 只带 channelCode，不带租户上下文；若两个租户把同一个
                //    编号共享给同一上级，下级收到点播时无法判断该路由到哪条共享记录，
                //    因此必须在共享入口就拦住。DELETING 的待删记录不占用编号。
                List<GbPlatformChannelModel> codeExists =
                        gbPlatformChannelRepo.findByPlatformIdAndChannelCode(platformId, code);
                if (codeExists.stream()
                        .anyMatch(s -> s.getPushStatus() != GbPushStatusEnum.DELETING)) {
                    result.addFail(type, item.getSourceId(), name,
                            "上级通道编号已被占用（同一上级平台下不允许重复）：" + code);
                    continue;
                }
                model.setChannelCode(code);
                model.setChannelName(StrUtil.blankToDefault(item.getChannelName(), info.getChannelName()));
                model.setManufacturer(StrUtil.blankToDefault(item.getManufacturer(), info.getManufacturer()));
                model.setModel(StrUtil.blankToDefault(item.getModel(), info.getModel()));
                model.setOwner(StrUtil.blankToDefault(item.getOwner(), info.getOwner()));
                model.setCivilCode(StrUtil.blankToDefault(item.getCivilCode(), info.getCivilCode()));
                model.setAddress(StrUtil.blankToDefault(item.getAddress(), info.getAddress()));
                model.setLng(StrUtil.blankToDefault(item.getLng(), info.getLng()));
                model.setLat(StrUtil.blankToDefault(item.getLat(), info.getLat()));
                model.setRemark(item.getRemark());
                model.setEnabled(item.getEnabled() == null || item.getEnabled());
                model.setPushStatus(GbPushStatusEnum.PENDING);
                model.setSyncTime(new Date());

                GbPlatformChannelModel saved = gbPlatformChannelRepo.save(model);
                toPush.add(saved);
                result.addSuccess();
                gbChannelShareLogService.log(tenantId, platform, item.getSourceType(), item.getSourceId(),
                        name, "SHARE", true, null);
            } catch (Exception e) {
                log.error("共享通道失败: sourceType={}, sourceId={}", type, item.getSourceId(), e);
                result.addFail(type, item.getSourceId(), name, "保存失败：" + e.getMessage());
                gbChannelShareLogService.log(tenantId, platform, item.getSourceType(), item.getSourceId(),
                        name, "SHARE", false, e.getMessage());
            }
        }

        // 统一推送目录；失败不回滚共享关系，仅标记状态供后续补发
        if (!toPush.isEmpty()) {
            boolean ok = gbPlatformCatalogPush.push(platform, GbPlatformChannelPushEvent.ADD, toPush);
            if (ok) {
                gbPlatformCatalogPush.markPushed(toPush);
            } else {
                gbPlatformCatalogPush.markFailed(toPush, "上级平台离线或推送失败，等待重连后补发");
            }
        }
        return result;
    }

    /**
     * 取消共享：上级在线时发送 DEL 目录通知，离线标记 DELETING 待重连补发。
     */
    @Transactional
    public void cancelShare(Long id, Long tenantId) {
        GbPlatformChannelModel model = gbPlatformChannelRepo.findById(id).orElse(null);
        if (model == null || !tenantId.equals(model.getTenantId())) {
            return;
        }
        GbPlatformModel platform = gbPlatformRepo.findById(model.getPlatformId()).orElse(null);
        if (platform == null) {
            gbPlatformChannelRepo.delete(model);
            return;
        }

        boolean online = gbPlatformManager.getSession(platform.getId()) != null
                && gbPlatformManager.getSession(platform.getId()).isRegistered();
        if (online) {
            boolean ok = gbPlatformCatalogPush.push(platform, GbPlatformChannelPushEvent.DEL, List.of(model));
            if (ok) {
                gbPlatformChannelRepo.delete(model);
                gbChannelShareLogService.log(tenantId, platform, model.getSourceType(), model.getSourceId(),
                        model.getChannelName(), "CANCEL", true, null);
                return;
            }
        }
        // 离线或推送失败：保留记录并标记待删除，恢复连接后补发
        model.setPushStatus(GbPushStatusEnum.DELETING);
        model.setEnabled(false);
        model.setPushError("等待上级平台重连后补发目录删除通知");
        gbPlatformChannelRepo.save(model);
        gbChannelShareLogService.log(tenantId, platform, model.getSourceType(), model.getSourceId(),
                model.getChannelName(), "CANCEL", true, "上级离线，已标记待删除");
    }

    /**
     * 批量取消共享。
     */
    @Transactional
    public GbBatchResultBean cancelShareBatch(List<Long> ids, Long tenantId) {
        GbBatchResultBean result = new GbBatchResultBean();
        for (Long id : ids) {
            GbPlatformChannelModel model = gbPlatformChannelRepo.findById(id).orElse(null);
            if (model == null || !tenantId.equals(model.getTenantId())) {
                result.addFail("UNKNOWN", id, null, "共享记录不存在");
                continue;
            }
            cancelShare(id, tenantId);
            result.addSuccess();
        }
        return result;
    }

    /**
     * 启用 / 停用共享，并同步目录状态。
     */
    @Transactional
    public void setEnabled(Long id, Long tenantId, boolean enabled) {
        GbPlatformChannelModel model = gbPlatformChannelRepo.findById(id).orElse(null);
        if (model == null || !tenantId.equals(model.getTenantId())) {
            return;
        }
        GbPlatformModel platform = gbPlatformRepo.findById(model.getPlatformId()).orElse(null);
        if (platform == null) {
            return;
        }
        model.setEnabled(enabled);
        gbChannelShareLogService.log(tenantId, platform, model.getSourceType(), model.getSourceId(),
                model.getChannelName(), enabled ? "ENABLE" : "DISABLE", true, null);
        if (enabled) {
            model.setPushStatus(GbPushStatusEnum.PENDING);
            boolean ok = gbPlatformCatalogPush.push(platform, GbPlatformChannelPushEvent.ADD, List.of(model));
            if (ok) {
                gbPlatformCatalogPush.markPushed(List.of(model));
                return;
            }
        } else {
            model.setPushStatus(GbPushStatusEnum.DELETING);
            boolean ok = gbPlatformCatalogPush.push(platform, GbPlatformChannelPushEvent.DEL, List.of(model));
            if (ok) {
                model.setPushStatus(GbPushStatusEnum.SUCCESS);
                model.setLastPushTime(new Date());
            }
        }
        gbPlatformChannelRepo.save(model);
    }

    /**
     * 重新推送目录。
     */
    @Transactional
    public GbBatchResultBean repushCatalog(List<Long> ids, Long tenantId) {
        GbBatchResultBean result = new GbBatchResultBean();
        for (Long id : ids) {
            GbPlatformChannelModel model = gbPlatformChannelRepo.findById(id).orElse(null);
            if (model == null || !tenantId.equals(model.getTenantId())) {
                result.addFail("UNKNOWN", id, null, "共享记录不存在");
                continue;
            }
            GbPlatformModel platform = gbPlatformRepo.findById(model.getPlatformId()).orElse(null);
            GbPlatformChannelPushEvent event = Boolean.FALSE.equals(model.getEnabled())
                    ? GbPlatformChannelPushEvent.DEL : GbPlatformChannelPushEvent.ADD;
            boolean ok = platform != null && gbPlatformCatalogPush.push(platform, event, List.of(model));
            if (ok) {
                gbPlatformCatalogPush.markPushed(List.of(model));
                result.addSuccess();
                gbChannelShareLogService.log(tenantId, platform, model.getSourceType(), model.getSourceId(),
                        model.getChannelName(), "PUSH_SUCCESS", true, null);
            } else {
                gbPlatformCatalogPush.markFailed(List.of(model), "上级平台离线，等待重连后补发");
                result.addFail(itemSourceType(model), model.getSourceId(), model.getChannelName(),
                        "上级平台离线，已标记待推送");
                gbChannelShareLogService.log(tenantId, platform, model.getSourceType(), model.getSourceId(),
                        model.getChannelName(), "PUSH_FAIL", false, "上级平台离线");
            }
        }
        return result;
    }

    /**
     * 编辑共享信息；若国标编号变化，先删旧目录再增新目录，避免上级重复。
     */
    @Transactional
    public GbPlatformChannelModel updateShareInfo(GbPlatformChannelModel update, Long tenantId) {
        GbPlatformChannelModel model = gbPlatformChannelRepo.findById(update.getId()).orElse(null);
        if (model == null || !tenantId.equals(model.getTenantId())) {
            return null;
        }
        String oldCode = model.getChannelCode();
        String newCode = StrUtil.isNotBlank(update.getChannelCode()) ? update.getChannelCode() : oldCode;

        if (!oldCode.equals(newCode)) {
            // 与新增共享保持一致：同一上级平台下跨租户编号唯一。
            // 编辑只能改自己这条记录，所以排除当前记录自身；
            // DELETING（已取消待补发删除）的记录不占用编号。
            List<GbPlatformChannelModel> codeExists =
                    gbPlatformChannelRepo.findByPlatformIdAndChannelCode(model.getPlatformId(), newCode);
            boolean occupied = codeExists.stream()
                    .anyMatch(s -> !s.getId().equals(model.getId())
                            && s.getPushStatus() != GbPushStatusEnum.DELETING);
            if (occupied) {
                throw new IllegalArgumentException(
                        "上级通道编号已被占用（同一上级平台下不允许重复）：" + newCode);
            }
        }

        // 只拷贝允许修改的字段，来源关联/租户/平台不可变
        BeanUtil.copyProperties(update, model,
                "id", "tenantId", "platformId", "sourceType", "sourceId",
                "createdAt", "updatedAt", "mediaId", "app", "deviceId",
                "pushStatus", "lastPushTime", "pushError");
        model.setChannelCode(newCode);

        GbPlatformModel platform = gbPlatformRepo.findById(model.getPlatformId()).orElse(null);
        if (platform != null) {
            if (!oldCode.equals(newCode)) {
                GbPlatformChannelModel old = new GbPlatformChannelModel();
                BeanUtil.copyProperties(model, old);
                old.setChannelCode(oldCode);
                gbPlatformCatalogPush.push(platform, GbPlatformChannelPushEvent.DEL, List.of(old));
            }
            boolean ok = gbPlatformCatalogPush.push(platform, GbPlatformChannelPushEvent.UPDATE, List.of(model));
            if (ok) {
                gbPlatformCatalogPush.markPushed(List.of(model));
            } else {
                gbPlatformCatalogPush.markFailed(List.of(model), "目录更新待重连后补发");
            }
        }
        return gbPlatformChannelRepo.save(model);
    }

    // ==================== helpers ====================

    private Page<GbChannelSourceInfo> pageList(List<GbChannelSourceInfo> all, Integer pi, Integer ps) {
        int page = Math.max(pi - 1, 0);
        int size = Math.max(ps, 1);
        int from = Math.min(page * size, all.size());
        int to = Math.min(from + size, all.size());
        return new PageImpl<>(all.subList(from, to), PageRequest.of(page, size), all.size());
    }

    private boolean containsIgnoreCase(String value, String keyword) {
        return value != null && value.toLowerCase().contains(keyword.toLowerCase());
    }

    private String sourceKey(GbChannelSourceTypeEnum type, Long sourceId) {
        return type + ":" + sourceId;
    }

    private String itemSourceType(GbPlatformChannelModel item) {
        return item.getSourceType() == null ? "UNKNOWN" : item.getSourceType().name();
    }
}
