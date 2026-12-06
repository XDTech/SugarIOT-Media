package org.sugar.media.controller.gb;

import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.service.gb.GbPlatformService;
import org.sugar.media.beans.gb.GbPlatformBean;

import org.sugar.media.utils.BeanConverterUtil;
import org.sugar.media.validation.gb.GbPlatformVal;
import org.sugar.media.beans.ResponseBean;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import cn.hutool.core.bean.BeanUtil;

import java.util.Optional;

import org.springframework.validation.annotation.Validated;

import java.util.List;

import jakarta.annotation.Resource;

/**
 * (GbPlatform)表控制层
 *
 * @author Tobin
 * @since 2026-09-11 09:09:00
 */
@RestController
@RequestMapping("/gb/platform")
@Validated  //单参数校验时我们需要，在方法的类上加上@Validated注解，否则校验不生效。
public class GbPlatformController {
    /**
     * 服务对象
     */
    @Resource
    private GbPlatformService gbPlatformService;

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
        BeanUtil.copyProperties(gbPlatformVal, gbPlatformModel, "createdAt", "updatedAt", "deleted");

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

}

