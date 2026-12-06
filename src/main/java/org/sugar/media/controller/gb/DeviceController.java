package org.sugar.media.controller.gb;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.sugar.media.beans.ResponseBean;
import org.sugar.media.beans.SocketMsgBean;
import org.sugar.media.beans.gb.ChannelBean;
import org.sugar.media.beans.gb.DeviceBean;
import org.sugar.media.enums.DeviceTypeEnum;
import org.sugar.media.enums.NetworkEnum;
import org.sugar.media.enums.SocketMsgEnum;
import org.sugar.media.enums.StatusEnum;
import org.sugar.media.model.gb.DeviceModel;
import org.sugar.media.security.UserSecurity;
import org.sugar.media.server.WebSocketServer;
import org.sugar.media.service.gb.ChannelService;
import org.sugar.media.service.gb.DeviceService;
import org.sugar.media.sipserver.sender.SipRequestSender;
import org.sugar.media.sipserver.manager.SipCacheService;
import org.sugar.media.sipserver.utils.SipConfUtils;
import org.sugar.media.utils.BeanConverterUtil;
import org.sugar.media.validation.gb.DeviceRegisterVal;

import java.util.Date;
import java.util.List;
import java.util.Optional;

/**
 * Date:2024/12/14 17:24:17
 * Author：Tobin
 * Description: 国标设备
 */

@RestController
@RequestMapping("/gb/device")
@Validated
public class DeviceController {

    @Resource
    private DeviceService deviceService;

    @Resource
    private ChannelService channelService;

    @Resource
    private UserSecurity userSecurity;

    @Resource
    private SipCacheService sipCacheService;

    @Resource
    private SipRequestSender sipRequestSender;

    @Resource
    private SipConfUtils sipConfUtils;

    @GetMapping("/page/list")
    public ResponseEntity<?> getDevicePageList(
            @RequestParam Integer pi,
            @RequestParam Integer ps,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) String host,
            @RequestParam(required = false) String deviceType,
            @RequestParam(required = false) String manufacturer,
            @RequestParam(required = false) String model,
            @RequestParam(required = false) String transport,
            @RequestParam(required = false) String netType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String synced) {

        Long tenantId = this.userSecurity.getCurrentTenantId();

        // 在线状态 / 同步状态依赖运行时数据，先取全量候选再内存过滤后分页；
        // 其余条件直接下推到数据库。
        boolean needMemoryFilter = org.springframework.util.StringUtils.hasText(status)
                || org.springframework.util.StringUtils.hasText(synced);
        Page<DeviceModel> devicePage;
        if (needMemoryFilter) {
            devicePage = this.deviceService.getDevicePageList(
                    1, Integer.MAX_VALUE, name, deviceId, host, deviceType,
                    manufacturer, model, transport, netType, tenantId);
        } else {
            devicePage = this.deviceService.getDevicePageList(
                    pi, ps, name, deviceId, host, deviceType,
                    manufacturer, model, transport, netType, tenantId);
        }

        List<DeviceBean> deviceBeans = BeanConverterUtil.convertList(devicePage.getContent(), DeviceBean.class);
        List<DeviceBean> filled = deviceBeans.stream().peek((deviceBean -> {
            deviceBean.setStatus(this.sipCacheService.isOnline(deviceBean.getDeviceId()) ? StatusEnum.online.getStatus() : StatusEnum.offline.getStatus());
            int size = this.channelService.getDeviceChannelList(deviceBean.getId()).size();
            deviceBean.setChannel(size);
        })).filter(bean -> {
            if (org.springframework.util.StringUtils.hasText(status)
                    && !status.equalsIgnoreCase(bean.getStatus())) {
                return false;
            }
            if (org.springframework.util.StringUtils.hasText(synced)) {
                boolean isSynced = bean.getSyncTime() != null;
                if ("true".equalsIgnoreCase(synced) && !isSynced) return false;
                if ("false".equalsIgnoreCase(synced) && isSynced) return false;
            }
            return true;
        }).toList();

        long total;
        List<DeviceBean> pageBeans;
        if (needMemoryFilter) {
            total = filled.size();
            int from = Math.max((pi - 1) * ps, 0);
            int to = Math.min(from + ps, filled.size());
            pageBeans = from >= filled.size() ? List.of() : filled.subList(from, to);
        } else {
            total = devicePage.getTotalElements();
            pageBeans = filled;
        }

        return ResponseEntity.ok(ResponseBean.success(total, pageBeans));
    }

    @GetMapping("/{deviceId}")
    public ResponseEntity<?> getDevice(@PathVariable Long deviceId) {

        Optional<DeviceModel> device = this.deviceService.getDevice(deviceId);

        if (device.isEmpty()) return ResponseEntity.ok(ResponseBean.fail());

        DeviceBean deviceBean = new DeviceBean();

        BeanUtil.copyProperties(device.get(), deviceBean);
        deviceBean.setStatus(this.sipCacheService.isOnline(deviceBean.getDeviceId()) ? StatusEnum.online.getStatus() : StatusEnum.offline.getStatus());
        int size = this.channelService.getDeviceChannelList(deviceBean.getId()).size();
        deviceBean.setChannel(size);


        return ResponseEntity.ok(ResponseBean.success(deviceBean));
    }

    /**
     * 用户注册国标设备 基本信息
     *
     * @param deviceRegisterVal
     * @return
     */
    @PostMapping("/register")
    public ResponseEntity<?> registerDevice(@RequestBody @Validated DeviceRegisterVal deviceRegisterVal) {

        Integer tenantCode = this.userSecurity.getCurrentTenantCode();
        String code = this.deviceService.createDeviceCode(tenantCode, deviceRegisterVal.getDeviceId());
        // 查询国标设备是否存在
        DeviceModel device = this.deviceService.getDevice(code);

        if (ObjectUtil.isNotEmpty(device)) {
            return ResponseEntity.ok(ResponseBean.fail("国标编码已存在"));
        }

        DeviceModel deviceModel = new DeviceModel();

        deviceModel.setName(deviceRegisterVal.getName());
        deviceModel.setPwd(deviceRegisterVal.getPwd());
        deviceModel.setDeviceId(code);
        deviceModel.setDeviceType(DeviceTypeEnum.valueOf(deviceRegisterVal.getDeviceType()));
        deviceModel.setTenantId(this.userSecurity.getCurrentTenantId());
        deviceModel.setEnablePull(deviceRegisterVal.isEnablePull());
        deviceModel.setAutoClose(deviceRegisterVal.getAutoClose());
        deviceModel.setEnableMp4(deviceRegisterVal.isEnableMp4());
        deviceModel.setNetType(NetworkEnum.valueOf(deviceRegisterVal.getNetType()));
        this.deviceService.createDevice(deviceModel);

        return ResponseEntity.ok(ResponseBean.success());

    }

    @PutMapping("/register")
    public ResponseEntity<?> updateDevice(@RequestBody @Validated(DeviceRegisterVal.Update.class) DeviceRegisterVal deviceRegisterVal) {

        Integer tenantCode = this.userSecurity.getCurrentTenantCode();
        String code = this.deviceService.createDeviceCode(tenantCode, deviceRegisterVal.getDeviceId());

        Optional<DeviceModel> deviceModel = this.deviceService.getDevice(deviceRegisterVal.getId());

        if (deviceModel.isEmpty()) return ResponseEntity.ok(ResponseBean.fail());

        // 查询国标设备是否存在
        DeviceModel device = this.deviceService.getDevice(code);

        if (ObjectUtil.isNotEmpty(device) && !device.getId().equals(deviceModel.get().getId())) {
            return ResponseEntity.ok(ResponseBean.fail("国标编码已存在"));
        }


        // 如果是修改了 sip id，先把旧的缓存全部清掉：
        // - deleteDevice 只删「在线状态」key（sip_device_keepalive_*）；
        // - delSipDevice 删「设备配置」key（sip_device:*）——这个必须删，
        //   否则旧国标编号仍留在缓存里，设备继续用旧编号也能通过注册鉴权，
        //   随后 DeviceInfo 回调按旧编号查库查不到，就会 new 出一个必填字段全空的 DeviceModel 导致落库校验失败。
        String oldDeviceId = deviceModel.get().getDeviceId();
        if (!code.equals(oldDeviceId)) {
            if (this.sipCacheService.isOnline(oldDeviceId)) {
                WebSocketServer.sendSystemMsg(new SocketMsgBean(SocketMsgEnum.gbOffline, new Date(), deviceRegisterVal.getName(), null));
            }
            this.sipCacheService.deleteDevice(oldDeviceId);
            this.sipCacheService.delSipDevice(oldDeviceId);
        }


        deviceModel.get().setName(deviceRegisterVal.getName());
        deviceModel.get().setPwd(deviceRegisterVal.getPwd());
        deviceModel.get().setDeviceId(code);
        deviceModel.get().setDeviceType(DeviceTypeEnum.valueOf(deviceRegisterVal.getDeviceType()));
        deviceModel.get().setEnablePull(deviceRegisterVal.isEnablePull());
        deviceModel.get().setAutoClose(deviceRegisterVal.getAutoClose());
        deviceModel.get().setEnableMp4(deviceRegisterVal.isEnableMp4());
        deviceModel.get().setNetType(NetworkEnum.valueOf(deviceRegisterVal.getNetType()));
        this.deviceService.createDevice(deviceModel.get());

        return ResponseEntity.ok(ResponseBean.success());

    }


    /**
     * 重新同步 device catalog
     *
     * @param deviceId
     * @return
     */
    @GetMapping("/sync/info/catalog/{deviceId}")
    public ResponseEntity<?> syncCatalog(@PathVariable Long deviceId) {


        Optional<DeviceModel> device = this.deviceService.getDevice(deviceId);

        if (device.isEmpty()) return ResponseEntity.ok(ResponseBean.fail());

        if (!this.sipCacheService.isOnline(device.get().getDeviceId())) {
            return ResponseEntity.ok(ResponseBean.fail("国标设备不在线"));
        }

        DeviceBean deviceBean = new DeviceBean();
        BeanUtil.copyProperties(device.get(), deviceBean);
        this.sipRequestSender.sendDeviceInfo(deviceBean);

        return ResponseEntity.ok(ResponseBean.success());

    }


    @DeleteMapping("/{deviceId}")
    public ResponseEntity<?> deleteDevice(@PathVariable Long deviceId) {


        Optional<DeviceModel> device = this.deviceService.getDevice(deviceId);

        if (device.isEmpty()) return ResponseEntity.ok(ResponseBean.fail());

        device.get().setDeviceId(StrUtil.format("{}-{}",device.get().getDeviceId(), DateUtil.date().getTime()));

        this.deviceService.deleteDevice(device.get());


        return ResponseEntity.ok(ResponseBean.success());


    }

    // 国标的系统配置

    @GetMapping("/system/config")
    public ResponseEntity<?> systemConfig() {
        return ResponseEntity.ok(ResponseBean.success(this.sipConfUtils));

    }

}
