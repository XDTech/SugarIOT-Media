package org.sugar.media.repository.gb;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;
import org.sugar.media.model.gb.GbPlatformChannelModel;

import java.util.List;

/**
 * (GbPlatformChannel)
 *
 * @author Tobin
 * @since 2026-09-13 12:24:56
 */
@Repository
public interface GbPlatformChannelRepo extends JpaRepository<GbPlatformChannelModel, Long>, JpaSpecificationExecutor<GbPlatformChannelModel> {

    /**
     * 统计某个上级平台已共享的通道数量（运行态展示用）。
     */
    long countByPlatformId(Long platformId);

    /**
     * 按上级平台 + 租户查询共享通道（目录查询响应用）。
     */
    List<GbPlatformChannelModel> findByPlatformIdAndTenantId(Long platformId, Long tenantId);
}
