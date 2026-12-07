package org.sugar.media.service.record;

import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.sugar.media.model.record.RecordCleanupLogModel;

import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;

/**
 * 录像清理日志查询服务（数据库分页，按当前租户隔离）。
 */
@Service
public class RecordCleanupLogService {

    @Resource
    private org.sugar.media.repository.record.RecordCleanupLogRepo recordCleanupLogRepo;

    /** 分页查询清理日志 */
    public Page<RecordCleanupLogModel> pageList(Integer pi, Integer ps, Long tenantId,
                                                String cleanupType, String status) {
        PageRequest pageRequest = PageRequest.of(Math.max(0, pi - 1), ps);
        Specification<RecordCleanupLogModel> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (tenantId != null) {
                predicates.add(cb.equal(root.get("tenantId"), tenantId));
            }
            if (StrUtil.isNotBlank(cleanupType)) {
                predicates.add(cb.equal(root.get("cleanupType"), cleanupType));
            }
            if (StrUtil.isNotBlank(status)) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        return recordCleanupLogRepo.findAll(spec, pageRequest);
    }
}
