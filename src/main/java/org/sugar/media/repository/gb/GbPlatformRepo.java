package org.sugar.media.repository.gb;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;
import org.sugar.media.model.gb.GbPlatformModel;

import java.util.List;

/**
 * (GbPlatform)
 *
 * @author Tobin
 * @since 2026-09-11 09:09:00
 */
@Repository
public interface GbPlatformRepo extends JpaRepository<GbPlatformModel, Long>, JpaSpecificationExecutor<GbPlatformModel> {

    /**
     * 根据上级平台国标编号（INVITE From 头 user）查找启用中的平台配置。
     * 同一编号理论上可以在不同租户/不同平台配置下重复，调用方需结合远端地址消歧。
     */
    List<GbPlatformModel> findByPlatformIdAndEnabledTrue(String platformId);
}
