package org.sugar.media.service.gb;

import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.sugar.media.model.gb.DeviceModel;
import org.sugar.media.model.gb.GbSipLogModel;
import org.sugar.media.repository.gb.DeviceRepo;
import org.sugar.media.repository.gb.GbSipLogRepo;

import java.util.ArrayList;
import java.util.List;

/**
 * 国标 SIP 通信日志服务。
 *
 * 写入由 sipserver 各处理器调用；写入失败只记日志，绝不阻断 SIP 报文处理。
 */
@Slf4j
@Service
public class GbSipLogService {

    /** 原始报文字段最大长度，避免心跳报文撑爆数据库 */
    private static final int MAX_DETAIL_LENGTH = 4000;

    @Resource
    private GbSipLogRepo gbSipLogRepo;

    @Resource
    private DeviceRepo deviceRepo;

    @Resource
    private org.sugar.media.repository.gb.GbPlatformRepo gbPlatformRepo;

    /**
     * 记录一条设备日志。自动按国标编号反查设备，补齐租户与设备名称。
     */
    public void record(GbSipLogModel entry) {
        save(entry, false);
    }

    /**
     * 记录一条级联平台日志。按 platformId 反查平台，补齐租户与平台名称。
     */
    public void recordPlatform(GbSipLogModel entry) {
        save(entry, true);
    }

    private void save(GbSipLogModel entry, boolean platformScope) {
        if (entry == null) {
            return;
        }
        if (platformScope) {
            if (entry.getPlatformId() == null) {
                return;
            }
        } else if (StrUtil.isBlank(entry.getDeviceId())) {
            return;
        }
        try {
            if (platformScope) {
                gbPlatformRepo.findById(entry.getPlatformId()).ifPresent(platform -> {
                    entry.setTenantId(platform.getTenantId());
                    entry.setPlatformName(platform.getName());
                    if (StrUtil.isBlank(entry.getDeviceId())) {
                        entry.setDeviceId(platform.getPlatformId());
                    }
                });
            } else {
                DeviceModel device = deviceRepo.findAllByDeviceId(entry.getDeviceId());
                if (device != null) {
                    entry.setTenantId(device.getTenantId());
                    if (StrUtil.isBlank(entry.getDeviceName())) {
                        entry.setDeviceName(StrUtil.isNotBlank(device.getName())
                                ? device.getName() : device.getDeviceName());
                    }
                }
            }
            if (StrUtil.isNotBlank(entry.getDetail()) && entry.getDetail().length() > MAX_DETAIL_LENGTH) {
                entry.setDetail(entry.getDetail().substring(0, MAX_DETAIL_LENGTH) + "\n...(已截断)");
            }
            gbSipLogRepo.save(entry);
        } catch (Exception e) {
            log.warn("写入国标 SIP 日志失败: platformId={}, deviceId={}, event={}, err={}",
                    entry.getPlatformId(), entry.getDeviceId(), entry.getEvent(), e.getMessage());
        }
    }

    /**
     * 按设备国标编号分页查询日志，按租户隔离。
     */
    public Page<GbSipLogModel> pageList(Integer pi, Integer ps, String deviceId, Long platformId,
                                        String direction, String messageType, Long tenantId) {
        PageRequest pageRequest = PageRequest.of(
                Math.max(pi - 1, 0), ps, Sort.by(Sort.Direction.DESC, "createdAt"));
        Specification<GbSipLogModel> spec = (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new ArrayList<>();
            if (tenantId != null) {
                predicates.add(cb.equal(root.get("tenantId"), tenantId));
            }
            if (StrUtil.isNotBlank(deviceId)) {
                predicates.add(cb.equal(root.get("deviceId"), deviceId.trim()));
            }
            if (platformId != null) {
                predicates.add(cb.equal(root.get("platformId"), platformId));
            }
            if (StrUtil.isNotBlank(direction)) {
                predicates.add(cb.equal(root.get("direction"), direction.trim().toUpperCase()));
            }
            if (StrUtil.isNotBlank(messageType)) {
                predicates.add(cb.equal(root.get("messageType"), messageType.trim().toUpperCase()));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        return gbSipLogRepo.findAll(spec, pageRequest);
    }

    /**
     * 定期清理 7 天前的日志，避免心跳报文把表撑爆。
     * 每 5 分钟删一批，单批最多 2000 条，避免长事务。
     */
    @Scheduled(fixedDelay = 300_000)
    public void purgeOldLogs() {
        try {
            java.util.Date threshold = new java.util.Date(
                    System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000);
            Page<GbSipLogModel> expired = gbSipLogRepo.findAll(
                    (root, query, cb) -> cb.lessThan(root.get("createdAt"), threshold),
                    PageRequest.of(0, 2000));
            if (!expired.isEmpty()) {
                gbSipLogRepo.deleteAllInBatch(expired.getContent());
                log.info("清理过期国标 SIP 日志 {} 条", expired.getNumberOfElements());
            }
        } catch (Exception e) {
            log.warn("清理国标 SIP 日志失败: {}", e.getMessage());
        }
    }
}
