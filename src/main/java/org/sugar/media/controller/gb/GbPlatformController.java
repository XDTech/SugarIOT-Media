package org.sugar.media.controller.gb;

import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.service.gb.GbPlatformService;
import org.sugar.media.beans.gb.GbPlatformBean;
import org.sugar.media.enums.GbPushStatusEnum;

import org.sugar.media.utils.BeanConverterUtil;
import org.sugar.media.validation.gb.GbPlatformVal;
import org.sugar.media.security.UserSecurity;
import org.sugar.media.sipclient.GbPlatformManager;
import org.sugar.media.sipclient.GbPlatformRegister;
import org.sugar.media.sipclient.GbPlatformSession;
import org.sugar.media.sipserver.SipServer;
import org.sugar.media.sipserver.utils.SipConfUtils;
import org.sugar.media.sipserver.utils.SipLogRecorder;
import org.sugar.media.repository.gb.GbPlatformChannelRepo;
import org.sugar.media.beans.ResponseBean;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;

import javax.sip.ListeningPoint;
import javax.sip.SipProvider;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.validation.annotation.Validated;

import java.util.List;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

/**
 * (GbPlatform)表控制层
 *
 * @author Tobin
 * @since 2026-09-11 09:09:00
 */
@Slf4j
@RestController
@RequestMapping("/gb/platform")
@Validated  //单参数校验时我们需要，在方法的类上加上@Validated注解，否则校验不生效。
public class GbPlatformController {
    /**
     * 服务对象
     */
    @Resource
    private GbPlatformService gbPlatformService;

    @Resource
    private UserSecurity userSecurity;

    @Resource
    private GbPlatformManager platformManager;

    @Resource
    private GbPlatformRegister platformRegister;

    @Resource
    private SipConfUtils sipConfUtils;

    @Resource
    private GbPlatformChannelRepo gbPlatformChannelRepo;

    @Resource
    private SipLogRecorder sipLogRecorder;

    /**
     * 分页查询
     *
     * @return 查询结果
     */
    @GetMapping("/page/list")
    public ResponseEntity<?> getGbPlatformPageList(@RequestParam Integer pi, @RequestParam Integer ps) {


        Page<GbPlatformModel> gbPlatformList = this.gbPlatformService.getGbPlatformPageList(pi, ps);


        List<GbPlatformBean> gbPlatformBeans = BeanConverterUtil.convertList(gbPlatformList.getContent(), GbPlatformBean.class);

        // 填充运行态字段：注册状态 / 共享通道数 / 最后注册时间均来自 sipclient 会话与共享通道表，
        // 避免前端列表页只能依据 enabled 派生出"离线"的假象。
        List<GbPlatformModel> platforms = gbPlatformList.getContent();
        for (int i = 0; i < gbPlatformBeans.size() && i < platforms.size(); i++) {
            GbPlatformModel platform = platforms.get(i);
            GbPlatformBean bean = gbPlatformBeans.get(i);
            GbPlatformSession session = this.platformManager.getSession(platform.getId());
            bean.setRegisterStatus(resolveRegisterStatus(platform, session));
            bean.setChannelCount(this.gbPlatformChannelRepo.countByPlatformIdAndPushStatusNot(
                    platform.getId(), GbPushStatusEnum.DELETING));
            bean.setLastRegisterTime(session == null ? null : formatTime(session.getLastRegisterTime()));
        }

        return ResponseEntity.ok(ResponseBean.success(gbPlatformList.getTotalElements(), gbPlatformBeans));


    }

    /**
     * 通过主键查询单条数据
     *
     * @param id 主键
     * @return 单条数据
     */
    @GetMapping("/{id}")
    public ResponseEntity<?> getGbPlatform(@PathVariable("id") Long id) {

        Optional<GbPlatformModel> gbPlatformModel = this.gbPlatformService.getGbPlatform(id);
        if (gbPlatformModel.isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }


        GbPlatformBean gbPlatformBean = new GbPlatformBean();

        BeanUtil.copyProperties(gbPlatformModel.get(), gbPlatformBean);

        return ResponseEntity.ok(ResponseBean.success(gbPlatformBean));

    }

    /**
     * 新增数据
     *
     * @param gbPlatformVal, 实体
     * @return 新增结果
     */
    @PostMapping
    public ResponseEntity<?> createGbPlatform(@RequestBody @Validated(GbPlatformVal.Create.class) GbPlatformVal gbPlatformVal) {


        GbPlatformModel gbPlatformModel = new GbPlatformModel();
        BeanUtil.copyProperties(gbPlatformVal, gbPlatformModel);
        // tenantId 不信任前端传值，统一取当前登录租户（GbPlatformModel.tenantId 为 @NotNull）
        gbPlatformModel.setTenantId(this.userSecurity.getCurrentTenantId());

        this.gbPlatformService.createGbPlatform(gbPlatformModel);


        GbPlatformBean gbPlatformBean = new GbPlatformBean();

        BeanUtil.copyProperties(gbPlatformModel, gbPlatformBean);


        return ResponseEntity.ok(ResponseBean.success(gbPlatformBean));
    }

    /**
     * 编辑数据
     *
     * @param gbPlatformVal 实体
     * @return 编辑结果
     */
    @PutMapping
    public ResponseEntity<?> updateGbPlatform(@RequestBody @Validated(GbPlatformVal.Update.class) GbPlatformVal gbPlatformVal) {

        Optional<GbPlatformModel> gbPlatformOptional = this.gbPlatformService.getGbPlatform(gbPlatformVal.getId());
        if (gbPlatformOptional.isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }

        GbPlatformModel gbPlatformModel = gbPlatformOptional.get();
        // 忽略 tenantId：前端表单不含该字段，全量拷贝会把库里的原值覆盖成 null，
        // 触发 GbPlatformModel 的 @NotNull 校验导致事务提交失败。租户归属不允许编辑改变。
        BeanUtil.copyProperties(gbPlatformVal, gbPlatformModel, "createdAt", "updatedAt", "deleted", "tenantId");

        this.gbPlatformService.updateGbPlatform(gbPlatformModel);


        GbPlatformBean gbPlatformBean = new GbPlatformBean();

        BeanUtil.copyProperties(gbPlatformModel, gbPlatformBean);


        return ResponseEntity.ok(ResponseBean.success(gbPlatformBean));
    }

    /**
     * 删除数据
     *
     * @param id 主键
     * @return 删除是否成功
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteGbPlatformById(@PathVariable("id") Long id) {

        Optional<GbPlatformModel> gbPlatformModel = this.gbPlatformService.getGbPlatform(id);
        if (gbPlatformModel.isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }

        this.gbPlatformService.deleteGbPlatform(id);
        return ResponseEntity.ok(ResponseBean.success());
    }

    // ==================== SIP 操作 ====================
    // 上级平台注册会话由 sipclient 维护：GbPlatformManager 管 session / Call-ID 映射，
    // GbPlatformRegister 负责 REGISTER（含 Digest 认证）与 Expires:0 注销。

    /**
     * 立即注册 —— 向上级平台发送 REGISTER，401 时由 SipEventListener 自动带 Digest 重试
     */
    @PostMapping("/register/{id}")
    public ResponseEntity<?> registerGbPlatform(@PathVariable("id") Long id) {
        Optional<GbPlatformModel> optional = this.gbPlatformService.getGbPlatform(id);
        if (optional.isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }

        GbPlatformModel platform = optional.get();
        if (Boolean.FALSE.equals(platform.getEnabled())) {
            return ResponseEntity.ok(ResponseBean.fail("平台已停用，无法注册"));
        }

        GbPlatformSession session = this.platformManager.getOrCreateSession(platform);
        session.setUnregistering(false);

        String callId = this.platformRegister.register(session);
        if (StrUtil.isBlank(callId)) {
            session.setLastRegisterError("REGISTER 发送失败，请检查 SIP 服务与平台配置");
            return ResponseEntity.ok(ResponseBean.fail("REGISTER 发送失败，请检查 SIP 服务与平台配置"));
        }

        // 响应是异步的：必须绑定 Call-ID，SipEventListener 才能把 401/200 关联到该平台
        this.platformManager.bindCallId(session);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("platformId", id);
        data.put("callId", callId);
        data.put("status", "registering");
        log.info("手动注册已提交: platform={}, callId={}", platform.getPlatformId(), callId);
        sipLogRecorder.platform(platform, "OUT", "REGISTER", "手动触发注册", null, "INFO",
                "callId=" + callId, callId);
        return ResponseEntity.ok(ResponseBean.success(data));
    }

    /**
     * 注销 —— 向上级平台发送 Expires:0 的 REGISTER，释放注册会话
     */
    @PostMapping("/unregister/{id}")
    public ResponseEntity<?> unregisterGbPlatform(@PathVariable("id") Long id) {
        Optional<GbPlatformModel> optional = this.gbPlatformService.getGbPlatform(id);
        if (optional.isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }

        GbPlatformSession session = this.platformManager.getSession(id);
        if (session == null || session.getCallId() == null) {
            return ResponseEntity.ok(ResponseBean.success("当前未注册，无需注销"));
        }

        String callId = this.platformRegister.unregister(session);
        if (StrUtil.isBlank(callId)) {
            return ResponseEntity.ok(ResponseBean.fail("注销请求发送失败"));
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("platformId", id);
        data.put("callId", callId);
        data.put("status", "offline");
        log.info("手动注销已提交: platform={}, callId={}", optional.get().getPlatformId(), callId);
        sipLogRecorder.platform(optional.get(), "OUT", "REGISTER", "手动触发注销", null, "INFO",
                "callId=" + callId, callId);
        return ResponseEntity.ok(ResponseBean.success(data));
    }

    /**
     * 重启注册 —— 先注销旧会话，再用新的 Call-ID / From-Tag / CSeq 重新注册
     */
    @PostMapping("/restart/{id}")
    public ResponseEntity<?> restartGbPlatform(@PathVariable("id") Long id) {
        Optional<GbPlatformModel> optional = this.gbPlatformService.getGbPlatform(id);
        if (optional.isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }

        GbPlatformModel platform = optional.get();
        if (Boolean.FALSE.equals(platform.getEnabled())) {
            return ResponseEntity.ok(ResponseBean.fail("平台已停用，无法注册"));
        }

        GbPlatformSession session = this.platformManager.getOrCreateSession(platform);

        // 旧 Call-ID 的注销响应不再需要关联，解绑避免误更新运行态
        String oldCallId = session.getCallId();
        if (oldCallId != null) {
            this.platformRegister.unregister(session);
            this.platformManager.unbindCallId(oldCallId);
        }

        session.reset();
        String callId = this.platformRegister.register(session);
        if (StrUtil.isBlank(callId)) {
            session.setLastRegisterError("重启注册失败，REGISTER 发送异常");
            return ResponseEntity.ok(ResponseBean.fail("重启注册失败，REGISTER 发送异常"));
        }

        this.platformManager.bindCallId(session);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("platformId", id);
        data.put("callId", callId);
        data.put("status", "registering");
        log.info("重启注册已提交: platform={}, newCallId={}", platform.getPlatformId(), callId);
        sipLogRecorder.platform(platform, "OUT", "REGISTER", "手动重启注册", null, "INFO",
                "oldCallId=" + oldCallId + ", newCallId=" + callId, callId);
        return ResponseEntity.ok(ResponseBean.success(data));
    }

    /**
     * 查询级联运行状态 —— 注册 / 心跳 / SIP 连接 / 订阅 / 推流等运行态信息。
     * 运行态数据来自内存中的 GbPlatformSession，不写入配置表。
     */
    @GetMapping("/runtime/{id}")
    public ResponseEntity<?> getGbPlatformRuntime(@PathVariable("id") Long id) {
        Optional<GbPlatformModel> optional = this.gbPlatformService.getGbPlatform(id);
        if (optional.isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }

        GbPlatformModel platform = optional.get();
        GbPlatformSession session = this.platformManager.getSession(id);

        Map<String, Object> runtime = new LinkedHashMap<>();
        runtime.put("platformId", id);
        runtime.put("registerStatus", resolveRegisterStatus(platform, session));
        runtime.put("lastRegisterTime", session == null ? null : formatTime(session.getLastRegisterTime()));
        runtime.put("lastHeartbeatTime", session == null ? null : formatTime(session.getLastKeepaliveTime()));
        runtime.put("registerError", session == null ? null : session.getLastRegisterError());
        runtime.put("expireAt", session == null || session.getLastRegisterTime() <= 0 || platform.getExpires() == null
                ? null
                : formatTime(session.getLastRegisterTime() + platform.getExpires() * 1000L));
        runtime.put("sharedChannelCount",
                this.gbPlatformChannelRepo.countByPlatformIdAndPushStatusNot(id, GbPushStatusEnum.DELETING));
        // 级联推流会话当前由 sipserver/INVITE 流程管理，尚未按平台维度统计
        runtime.put("pushCount", 0);
        runtime.put("mediaServerId", this.sipConfUtils.getId());
        runtime.put("pushError", null);

        Map<String, Object> sip = new LinkedHashMap<>();
        sip.put("callId", session == null ? null : session.getCallId());
        sip.put("cseq", session == null ? 0 : session.getCseq());
        sip.put("realm", session == null ? null : session.getRealm());
        sip.put("expires", platform.getExpires());
        sip.put("keepaliveInterval", session == null ? null : session.getKeepaliveInterval());
        sip.put("remoteIp", platform.getServerIp());
        sip.put("remotePort", platform.getServerPort());
        sip.put("transport", platform.getTransport());
        sip.put("localIp", null);
        sip.put("localPort", null);
        try {
            SipProvider provider = SipServer.udpSipProvider();
            if (provider != null && provider.getListeningPoint(ListeningPoint.UDP) != null) {
                sip.put("localIp", provider.getListeningPoint(ListeningPoint.UDP).getIPAddress());
                sip.put("localPort", provider.getListeningPoint(ListeningPoint.UDP).getPort());
            }
        } catch (Exception e) {
            log.warn("读取本地 SIP 监听地址失败: {}", e.getMessage());
        }
        runtime.put("sip", sip);

        Map<String, Object> subscriptions = new LinkedHashMap<>();
        subscriptions.put("alarm", false);
        subscriptions.put("catalog", false);
        subscriptions.put("mobilePosition", false);
        subscriptions.put("note", "上级平台订阅状态尚未接入运行态记录");
        runtime.put("subscriptions", subscriptions);

        return ResponseEntity.ok(ResponseBean.success(runtime));
    }

    private String resolveRegisterStatus(GbPlatformModel platform, GbPlatformSession session) {
        if (Boolean.FALSE.equals(platform.getEnabled())) {
            return "disabled";
        }
        if (session == null || session.isUnregistering()) {
            return "offline";
        }
        if (session.isRegistered()) {
            return "online";
        }
        if (StrUtil.isNotBlank(session.getLastRegisterError())) {
            return "error";
        }
        if (StrUtil.isBlank(session.getCallId())) {
            return "offline";
        }
        return "registering";
    }

    private String formatTime(long millis) {
        if (millis <= 0) {
            return null;
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(millis));
    }

}

