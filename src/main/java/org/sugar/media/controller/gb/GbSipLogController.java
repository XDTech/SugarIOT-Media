package org.sugar.media.controller.gb;

import jakarta.annotation.Resource;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;

import java.util.Map;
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
     * 国标 SIP 日志多维分页查询（数据库分页），自动按当前租户隔离。
     *
     * <p>设备台账传 deviceId，级联平台台账传 platformId；其余为可选筛选条件。</p>
     */
    @GetMapping("/page/list")
    public ResponseEntity<?> pageList(
            @RequestParam Integer pi,
            @RequestParam Integer ps,
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) Long platformId,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) String messageType,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String event,
            @RequestParam(required = false) String callId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime) {
        Page<GbSipLogModel> page = gbSipLogService.pageList(
                pi, ps, deviceId, platformId, direction, messageType,
                userSecurity.getCurrentTenantId(), result, event, callId,
                keyword, startTime, endTime);
        return ResponseEntity.ok(ResponseBean.success(page.getTotalElements(), page.getContent()));
    }

    /**
     * 按当前查询条件统计日志概况（总数/成功/失败/收到/发出），用于台账顶部统计卡。
     */
    @GetMapping("/stat")
    public ResponseEntity<?> stat(
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) Long platformId,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) String messageType,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String event,
            @RequestParam(required = false) String callId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime) {
        Map<String, Long> stat = gbSipLogService.stat(
                deviceId, platformId, direction, messageType,
                userSecurity.getCurrentTenantId(), result, event, callId,
                keyword, startTime, endTime);
        return ResponseEntity.ok(ResponseBean.success(stat));
    }
}
