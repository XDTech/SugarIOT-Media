package org.sugar.media.controller.gb;

import jakarta.annotation.Resource;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.sugar.media.beans.ResponseBean;
import org.sugar.media.model.gb.GbSipLogModel;
import org.sugar.media.security.UserSecurity;
import org.sugar.media.service.gb.GbSipLogService;

/**
 * 国标 SIP 通信日志查询接口（设备信息弹窗「日志」页签使用）。
 */
@RestController
@RequestMapping("/gb/sip/log")
public class GbSipLogController {

    @Resource
    private GbSipLogService gbSipLogService;

    @Resource
    private UserSecurity userSecurity;

    /**
     * 按设备国标编号分页查询 SIP 日志，自动按当前租户隔离。
     */
    @GetMapping("/page/list")
    public ResponseEntity<?> pageList(
            @RequestParam Integer pi,
            @RequestParam Integer ps,
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) Long platformId,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) String messageType) {
        Page<GbSipLogModel> page = gbSipLogService.pageList(
                pi, ps, deviceId, platformId, direction, messageType,
                userSecurity.getCurrentTenantId());
        return ResponseEntity.ok(ResponseBean.success(page.getTotalElements(), page.getContent()));
    }
}
