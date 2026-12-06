package org.sugar.media.service.gb;

import cn.hutool.core.date.DateUtil;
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
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
     * 国标 SIP 日志多维查询条件。
     *
     * <p>设备日志台账与级联平台日志台账共用一套查询条件，
     * 由调用方传入 deviceId 或 platformId 将数据限定到具体对象。</p>
     */
    public static class LogQuery {
        public String deviceId;
        public Long platformId;
        public String direction;
        public String messageType;
        public String result;
        public String event;
        public String callId;
        public String keyword;
        public String startTime;
        public String endTime;
        public Long tenantId;
    }

    /**
     * 构建日志查询的 Specification（数据库层过滤，避免把全表拉到内存）。
     *
     * <p>keyword 对事件摘要、原始报文、Call-ID、对端编号、响应码等做模糊匹配；
     * 时间范围按 createdAt 过滤，解析失败的时间串会被忽略而不是中断查询。</p>
     */
    private Specification<GbSipLogModel> buildSpec(LogQuery q) {
        return (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new ArrayList<>();
            if (q.tenantId != null) {
                predicates.add(cb.equal(root.get("tenantId"), q.tenantId));
            }
            if (StrUtil.isNotBlank(q.deviceId)) {
                predicates.add(cb.equal(root.get("deviceId"), q.deviceId.trim()));
            }
            if (q.platformId != null) {
                predicates.add(cb.equal(root.get("platformId"), q.platformId));
            }
            if (StrUtil.isNotBlank(q.direction)) {
                predicates.add(cb.equal(root.get("direction"), q.direction.trim().toUpperCase()));
            }
            if (StrUtil.isNotBlank(q.messageType)) {
                predicates.add(cb.equal(root.get("messageType"), q.messageType.trim().toUpperCase()));
            }
            if (StrUtil.isNotBlank(q.result)) {
                predicates.add(cb.equal(root.get("result"), q.result.trim().toUpperCase()));
            }
            if (StrUtil.isNotBlank(q.event)) {
                predicates.add(cb.like(root.get("event"), "%" + q.event.trim() + "%"));
            }
            if (StrUtil.isNotBlank(q.callId)) {
                predicates.add(cb.like(root.get("callId"), "%" + q.callId.trim() + "%"));
            }
            if (StrUtil.isNotBlank(q.keyword)) {
                String pattern = "%" + q.keyword.trim() + "%";
                predicates.add(cb.or(
                        cb.like(cb.coalesce(root.get("event"), ""), pattern),
                        cb.like(cb.coalesce(root.get("detail"), ""), pattern),
                        cb.like(cb.coalesce(root.get("callId"), ""), pattern),
                        cb.like(cb.coalesce(root.get("deviceId"), ""), pattern),
                        cb.like(cb.coalesce(root.get("deviceName"), ""), pattern),
                        cb.like(cb.coalesce(root.get("platformName"), ""), pattern),
                        cb.like(cb.coalesce(root.get("remoteHost"), ""), pattern)
                ));
            }
            addTimePredicate(predicates, root, cb, q.startTime, q.endTime);
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
    }

    /** 解析开始/结束时间并追加到谓词列表，解析失败的时间串忽略 */
    private void addTimePredicate(List<jakarta.persistence.criteria.Predicate> predicates,
                                  jakarta.persistence.criteria.Root<GbSipLogModel> root,
                                  jakarta.persistence.criteria.CriteriaBuilder cb,
                                  String startTime, String endTime) {
        if (StrUtil.isNotBlank(startTime)) {
            try {
                Date start = DateUtil.parse(startTime.trim());
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), start));
            } catch (Exception ignored) {
                log.warn("忽略非法的日志开始时间: {}", startTime);
            }
        }
        if (StrUtil.isNotBlank(endTime)) {
            try {
                // 结束日期补到当天 23:59:59，支持只传 yyyy-MM-dd
                Date end = DateUtil.parse(endTime.trim());
                if (endTime.trim().length() <= 10) {
                    end = DateUtil.endOfDay(end);
                }
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), end));
            } catch (Exception ignored) {
                log.warn("忽略非法的日志结束时间: {}", endTime);
            }
        }
    }

    private LogQuery toQuery(String deviceId, Long platformId, String direction, String messageType,
                             Long tenantId, String result, String event, String callId,
                             String keyword, String startTime, String endTime) {
        LogQuery q = new LogQuery();
        q.deviceId = deviceId;
        q.platformId = platformId;
        q.direction = direction;
        q.messageType = messageType;
        q.result = result;
        q.event = event;
        q.callId = callId;
        q.keyword = keyword;
        q.startTime = startTime;
        q.endTime = endTime;
        q.tenantId = tenantId;
        return q;
    }

    /**
     * 国标 SIP 日志多维分页查询（数据库分页）。
     */
    public Page<GbSipLogModel> pageList(Integer pi, Integer ps, String deviceId, Long platformId,
                                        String direction, String messageType, Long tenantId,
                                        String result, String event, String callId,
                                        String keyword, String startTime, String endTime) {
        PageRequest pageRequest = PageRequest.of(
                Math.max(pi - 1, 0), ps, Sort.by(Sort.Direction.DESC, "createdAt"));
        return gbSipLogRepo.findAll(
                buildSpec(toQuery(deviceId, platformId, direction, messageType, tenantId,
                        result, event, callId, keyword, startTime, endTime)),
                pageRequest);
    }

    /**
     * 按当前查询条件统计日志概况（总数/成功/失败/收到/发出），同样走数据库 count。
     */
    public Map<String, Long> stat(String deviceId, Long platformId, String direction, String messageType,
                                  Long tenantId, String result, String event, String callId,
                                  String keyword, String startTime, String endTime) {
        LogQuery base = toQuery(deviceId, platformId, direction, messageType, tenantId,
                result, event, callId, keyword, startTime, endTime);
        Map<String, Long> res = new LinkedHashMap<>();
        res.put("total", gbSipLogRepo.count(buildSpec(base)));
        res.put("success", countWith(resultFilter(base, "SUCCESS")));
        res.put("fail", countWith(resultFilter(base, "FAIL")));
        res.put("in", countWith(directionFilter(base, "IN")));
        res.put("out", countWith(directionFilter(base, "OUT")));
        return res;
    }

    private LogQuery resultFilter(LogQuery base, String result) {
        LogQuery q = copy(base);
        q.result = result;
        return q;
    }

    private LogQuery directionFilter(LogQuery base, String direction) {
        LogQuery q = copy(base);
        q.direction = direction;
        return q;
    }

    private LogQuery copy(LogQuery s) {
        LogQuery q = new LogQuery();
        q.deviceId = s.deviceId;
        q.platformId = s.platformId;
        q.direction = s.direction;
        q.messageType = s.messageType;
        q.result = s.result;
        q.event = s.event;
        q.callId = s.callId;
        q.keyword = s.keyword;
        q.startTime = s.startTime;
        q.endTime = s.endTime;
        q.tenantId = s.tenantId;
        return q;
    }

    private long countWith(LogQuery q) {
        return gbSipLogRepo.count(buildSpec(q));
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
