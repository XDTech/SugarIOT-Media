package org.sugar.media.service.gb;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.sugar.media.enums.GbChannelSourceTypeEnum;
import org.sugar.media.model.gb.GbChannelShareLogModel;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.repository.gb.GbChannelShareLogRepo;
import org.sugar.media.security.UserSecurity;

import java.util.Date;

/**
 * 通道共享操作日志服务。
 */
@Service
public class GbChannelShareLogService {

    @Resource
    private GbChannelShareLogRepo repo;
    @Resource
    private UserSecurity userSecurity;

    public void log(Long tenantId, GbPlatformModel platform, GbChannelSourceTypeEnum sourceType,
                    Long sourceId, String channelName, String operation,
                    boolean success, String failReason) {
        try {
            GbChannelShareLogModel log = new GbChannelShareLogModel();
            log.setTenantId(tenantId);
            log.setOperateTime(new Date());
            try {
                var user = userSecurity.getCurrentAdminUser();
                if (user != null) {
                    log.setOperatorId(user.getId());
                    log.setOperatorName(user.getUsername());
                }
            } catch (Exception ignored) {
                // 系统内部调用可能没有登录上下文
            }
            if (platform != null) {
                log.setPlatformId(platform.getId());
                log.setPlatformName(platform.getName());
            }
            log.setSourceType(sourceType);
            log.setSourceId(sourceId);
            log.setChannelName(channelName);
            log.setOperation(operation);
            log.setResult(success ? "SUCCESS" : "FAIL");
            log.setFailReason(failReason);
            repo.save(log);
        } catch (Exception e) {
            // 日志失败不能影响业务
        }
    }
}
