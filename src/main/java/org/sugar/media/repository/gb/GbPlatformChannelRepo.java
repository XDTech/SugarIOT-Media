package org.sugar.media.repository.gb;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;
import org.sugar.media.enums.GbChannelSourceTypeEnum;
import org.sugar.media.enums.GbPushStatusEnum;
import org.sugar.media.model.gb.GbPlatformChannelModel;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * (GbPlatformChannel)
 *
 * @author Tobin
 * @since 2026-09-13 12:24:56
 */
@Repository
public interface GbPlatformChannelRepo extends JpaRepository<GbPlatformChannelModel, Long>, JpaSpecificationExecutor<GbPlatformChannelModel> {

    /** 统计某个上级平台已共享的通道数量（运行态展示用）。 */
    long countByPlatformId(Long platformId);

    /**
     * 统计有效共享通道数：排除 DELETING（已取消、待补发目录删除的中间态）。
     * 界面/运行态展示应使用此方法，避免取消共享后计数仍然偏大。
     */
    long countByPlatformIdAndPushStatusNot(Long platformId, GbPushStatusEnum pushStatus);

    /** 按上级平台 + 租户查询共享通道（目录查询响应用）。 */
    List<GbPlatformChannelModel> findByPlatformIdAndTenantId(Long platformId, Long tenantId);

    /** 查询某个平台下启用的共享通道（目录响应用）。 */
    List<GbPlatformChannelModel> findByPlatformIdAndTenantIdAndEnabledTrue(Long platformId, Long tenantId);

    /** 上级平台恢复连接后补发目录删除用。 */
    List<GbPlatformChannelModel> findByPlatformIdAndTenantIdAndPushStatus(
            Long platformId, Long tenantId, GbPushStatusEnum pushStatus);

    /** 上级平台恢复连接后补发目录新增/更新用。 */
    List<GbPlatformChannelModel> findByPlatformIdAndTenantIdAndPushStatusIn(
            Long platformId, Long tenantId, Collection<GbPushStatusEnum> pushStatuses);

    /** 重复共享校验：同一租户 + 平台 + 来源不能重复。 */
    Optional<GbPlatformChannelModel> findByTenantIdAndPlatformIdAndSourceTypeAndSourceId(
            Long tenantId, Long platformId, GbChannelSourceTypeEnum sourceType, Long sourceId);

    /** 国标编号唯一性校验：同一租户 + 平台下 channelCode 不能重复。 */
    Optional<GbPlatformChannelModel> findByTenantIdAndPlatformIdAndChannelCode(
            Long tenantId, Long platformId, String channelCode);

    /**
     * 同一上级平台下按共享编号查询（跨租户）。
     *
     * 业务强约束：共享给同一个上级平台的 channelCode 必须全局唯一，
     * 即使来自不同租户也不允许重复 —— 上级发来的 INVITE 只携带 channelCode，
     * 不带租户上下文，重复时下级无法判断该把流送给谁。
     */
    List<GbPlatformChannelModel> findByPlatformIdAndChannelCode(Long platformId, String channelCode);

    /** 统计某平台下各推送状态数量。 */
    long countByPlatformIdAndTenantIdAndPushStatus(
            Long platformId, Long tenantId, GbPushStatusEnum pushStatus);

    /**
     * 上级平台点播：按「租户 + 平台主键 + 共享编号」精确定位启用的共享通道。
     * 共享编号只在同一个上级平台下唯一，不同平台/租户下允许重复。
     */
    Optional<GbPlatformChannelModel> findByTenantIdAndPlatformIdAndChannelCodeAndEnabledTrue(
            Long tenantId, Long platformId, String channelCode);
}
