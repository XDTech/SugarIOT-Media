package org.sugar.media.controller.gb;

import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.service.gb.GbPlatformService;
import org.sugar.media.beans.gb.GbPlatformBean;

import org.sugar.media.utils.BeanConverterUtil;
import org.sugar.media.validation.gb.GbPlatformVal;
import org.sugar.media.security.UserSecurity;
import org.sugar.media.beans.ResponseBean;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import cn.hutool.core.bean.BeanUtil;

import java.util.Optional;

import org.springframework.validation.annotation.Validated;

import java.util.List;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

import java.util.HashMap;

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

    /**
     * 分页查询
     *
     * @return 查询结果
     */
    @GetMapping("/page/list")
    public ResponseEntity<?> getGbPlatformPageList(@RequestParam Integer pi, @RequestParam Integer ps) {


        Page<GbPlatformModel> gbPlatformList = this.gbPlatformService.getGbPlatformPageList(pi, ps);


        List<GbPlatformBean> gbPlatformBeans = BeanConverterUtil.convertList(gbPlatformList.getContent(), GbPlatformBean.class);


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

    // ==================== SIP 操作（TODO：待实现，先留空方法占位） ====================
    // 说明：以下接口对应 GB/T 28181 注册 / 注销 / 心跳 / 目录 / 点播 / 订阅等运行态能力。
    // 目前仅提供接口占位，返回成功；真实逻辑待 SIP 客户端模块实现后补充。
    // 前端入口见 gb.ts 的 fetchCascadingRegister / Unregister / Restart / Runtime。

    /**
     * TODO: 立即注册 —— 向上级平台发送 REGISTER（支持 Digest 认证、续注册）
     *
     * @param id 上级平台主键
     * @return 操作结果
     */
    @PostMapping("/register/{id}")
    public ResponseEntity<?> registerGbPlatform(@PathVariable("id") Long id) {
        log.warn("[TODO-SIP] 立即注册待实现, platformId={}", id);
        return ResponseEntity.ok(ResponseBean.success());
    }

    /**
     * TODO: 注销 —— 向上级平台发送注销 REGISTER，释放 SIP 会话
     *
     * @param id 上级平台主键
     * @return 操作结果
     */
    @PostMapping("/unregister/{id}")
    public ResponseEntity<?> unregisterGbPlatform(@PathVariable("id") Long id) {
        log.warn("[TODO-SIP] 注销待实现, platformId={}", id);
        return ResponseEntity.ok(ResponseBean.success());
    }

    /**
     * TODO: 重启注册 —— 停止当前注册任务后重新建立注册会话
     *
     * @param id 上级平台主键
     * @return 操作结果
     */
    @PostMapping("/restart/{id}")
    public ResponseEntity<?> restartGbPlatform(@PathVariable("id") Long id) {
        log.warn("[TODO-SIP] 重启注册待实现, platformId={}", id);
        return ResponseEntity.ok(ResponseBean.success());
    }

    /**
     * TODO: 查询级联运行状态 —— 返回注册状态、心跳、SIP 连接、订阅、推流等运行态信息
     *
     * @param id 上级平台主键
     * @return 运行态信息（当前返回空对象占位）
     */
    @GetMapping("/runtime/{id}")
    public ResponseEntity<?> getGbPlatformRuntime(@PathVariable("id") Long id) {
        log.warn("[TODO-SIP] 运行状态查询待实现, platformId={}", id);
        return ResponseEntity.ok(ResponseBean.success(new HashMap<>()));
    }

}

