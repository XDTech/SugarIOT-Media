package org.sugar.media.repository.gb;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;
import org.sugar.media.model.gb.GbSipLogModel;

/**
 * 国标 SIP 通信日志仓库。
 */
@Repository
public interface GbSipLogRepo
        extends JpaRepository<GbSipLogModel, Long>, JpaSpecificationExecutor<GbSipLogModel> {

}
