package org.sugar.media.repository.record;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.sugar.media.model.record.RecordPolicyModel;

import java.util.Optional;

/**
 * 录像存储策略仓库。一个租户最多一条策略，由 tenantId 唯一约束保证。
 */
@Repository
public interface RecordPolicyRepo extends JpaRepository<RecordPolicyModel, Long> {

    Optional<RecordPolicyModel> findByTenantId(Long tenantId);
}
