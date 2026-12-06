package org.sugar.media.controller.gb;

import org.sugar.media.model.gb.GbPlatformChannelModel;
import org.sugar.media.service.gb.GbPlatformChannelService;
import org.sugar.media.beans.gb.GbPlatformChannelBean;

import org.sugar.media.utils.BeanConverterUtil;
import org.sugar.media.validation.gb.GbPlatformChannelVal;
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
 * (GbPlatformChannel)表控制层
 *
 * @author Tobin
 * @since 2026-09-13 12:24:56
 */
@RestController
@RequestMapping("/gb/platform/channel")
@Validated  //单参数校验时我们需要，在方法的类上加上@Validated注解，否则校验不生效。
public class GbPlatformChannelController {
    /**
     * 服务对象
     */
    @Resource
    private GbPlatformChannelService gbPlatformChannelService;

    /**
     * 分页查询
     *
     * @return 查询结果
     */
    @GetMapping("/page/list")
    public ResponseEntity<?> getGbPlatformChannelPageList(@RequestParam Integer pi, @RequestParam Integer ps) {


        Page<GbPlatformChannelModel> gbPlatformChannelList = this.gbPlatformChannelService.getGbPlatformChannelPageList(pi, ps);


        List<GbPlatformChannelBean> gbPlatformChannelBeans = BeanConverterUtil.convertList(gbPlatformChannelList.getContent(), GbPlatformChannelBean.class);


        return ResponseEntity.ok(ResponseBean.success(gbPlatformChannelList.getTotalElements(), gbPlatformChannelBeans));


    }

    /**
     * 通过主键查询单条数据
     *
     * @param id 主键
     * @return 单条数据
     */
    @GetMapping("/{id}")
    public ResponseEntity<?> getGbPlatformChannel(@PathVariable("id") Long id) {

        Optional<GbPlatformChannelModel> gbPlatformChannelModel = this.gbPlatformChannelService.getGbPlatformChannel(id);
        if (gbPlatformChannelModel.isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }


        GbPlatformChannelBean gbPlatformChannelBean = new GbPlatformChannelBean();

        BeanUtil.copyProperties(gbPlatformChannelModel.get(), gbPlatformChannelBean);

        return ResponseEntity.ok(ResponseBean.success(gbPlatformChannelBean));

    }

    /**
     * 新增数据
     *
     * @param gbPlatformChannelVal, 实体
     * @return 新增结果
     */
    @PostMapping
    public ResponseEntity<?> createGbPlatformChannel(
            @RequestBody @Validated(GbPlatformChannelVal.Create.class) GbPlatformChannelVal gbPlatformChannelVal
    ) {


        GbPlatformChannelModel gbPlatformChannelModel = new GbPlatformChannelModel();
        BeanUtil.copyProperties(gbPlatformChannelVal, gbPlatformChannelModel);

        this.gbPlatformChannelService.createGbPlatformChannel(gbPlatformChannelModel);


        GbPlatformChannelBean gbPlatformChannelBean = new GbPlatformChannelBean();

        BeanUtil.copyProperties(gbPlatformChannelModel, gbPlatformChannelBean);


        return ResponseEntity.ok(ResponseBean.success(gbPlatformChannelBean));
    }

    /**
     * 编辑数据
     *
     * @param gbPlatformChannelVal 实体
     * @return 编辑结果
     */
    @PutMapping
    public ResponseEntity<?> updateGbPlatformChannel(
            @RequestBody @Validated(GbPlatformChannelVal.Update.class) GbPlatformChannelVal gbPlatformChannelVal
    ) {

        Optional<GbPlatformChannelModel> gbPlatformChannelOptional = this.gbPlatformChannelService.getGbPlatformChannel(gbPlatformChannelVal.getId());
        if (gbPlatformChannelOptional.isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }

        GbPlatformChannelModel gbPlatformChannelModel = gbPlatformChannelOptional.get();
        BeanUtil.copyProperties(gbPlatformChannelVal, gbPlatformChannelModel, "createdAt", "updatedAt", "deleted");

        this.gbPlatformChannelService.updateGbPlatformChannel(gbPlatformChannelModel);


        GbPlatformChannelBean gbPlatformChannelBean = new GbPlatformChannelBean();

        BeanUtil.copyProperties(gbPlatformChannelModel, gbPlatformChannelBean);


        return ResponseEntity.ok(ResponseBean.success(gbPlatformChannelBean));
    }

    /**
     * 删除数据
     *
     * @param id 主键
     * @return 删除是否成功
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteGbPlatformChannelById(@PathVariable("id") Long id) {

        Optional<GbPlatformChannelModel> gbPlatformChannelModel = this.gbPlatformChannelService.getGbPlatformChannel(id);
        if (gbPlatformChannelModel.isEmpty()) {
            return ResponseEntity.ok(ResponseBean.fail("数据不存在"));
        }

        this.gbPlatformChannelService.deleteGbPlatformChannel(id);
        return ResponseEntity.ok(ResponseBean.success());
    }

}

