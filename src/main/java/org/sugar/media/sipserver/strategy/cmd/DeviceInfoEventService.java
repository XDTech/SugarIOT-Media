package org.sugar.media.sipserver.strategy.cmd;

import cn.hutool.core.util.ObjectUtil;
import cn.hutool.log.StaticLog;
import gov.nist.javax.sip.RequestEventExt;
import gov.nist.javax.sip.message.SIPRequest;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.sugar.media.beans.gb.DeviceBean;
import org.sugar.media.enums.StatusEnum;
import org.sugar.media.model.gb.DeviceModel;
import org.sugar.media.service.gb.ChannelService;
import org.sugar.media.service.gb.DeviceService;
import org.sugar.media.sipserver.sender.SipRequestSender;
import org.sugar.media.sipserver.sender.SipSenderService;
import org.sugar.media.sipserver.manager.SipCacheService;
import org.sugar.media.sipserver.utils.SipUtils;

import java.util.Date;

/**
 * Date:2024/12/10 13:46:20
 * Author：Tobin
 * Description: 设备信息回调
 */

@Slf4j
@Component
@SipCmdType("DeviceInfo")
public class DeviceInfoEventService implements SipCmdHandler {

    @Autowired
    private SipSenderService sipSenderService;

    @Resource
    private DeviceService deviceService;

    @Resource
    private SipUtils sipUtils;

    @Resource
    private SipCacheService sipCacheService;

    @Resource
    private SipRequestSender sipRequestSender;

    @Resource
    private ChannelService channelService;

    @Override
    public void processMessage(RequestEventExt evtExt) {


        SIPRequest request = (SIPRequest) evtExt.getRequest();
        String deviceId = this.sipUtils.getDeviceId((request));
        // 判断缓存是否存在

        DeviceBean sipDevice = this.sipCacheService.getSipDevice(deviceId);


        if (ObjectUtil.isEmpty(sipDevice)) {
            log.warn("[SIP服务] {}设备不在缓存中", deviceId);
            return;
        }
        // 获取设备信息后，应该每次都要更新设备信息
        DeviceModel device = this.deviceService.getDevice(deviceId);

        if (ObjectUtil.isNull(device)) {
            // 数据库按 deviceId 查不到，但缓存里存在该设备（注册鉴权已保证 sipDevice 非空）。
            // 典型场景：设备改了国标编号后旧编号缓存未清理，设备仍用旧编号注册。
            // 此时不能用空壳 DeviceModel 落库（deviceId/name/tenantId/deviceType 都是必填），
            // 先以缓存中的权威设备配置补齐这些字段，避免 JPA 校验失败。
            device = new DeviceModel();
            cn.hutool.core.bean.BeanUtil.copyProperties(sipDevice, device);
            // deviceId 以 SIP 报文解析出的为准，name 兜底用 sipDevice 的 name 或 deviceName
            device.setDeviceId(deviceId);
            if (cn.hutool.core.util.StrUtil.isBlank(device.getName())) {
                device.setName(cn.hutool.core.util.StrUtil.blankToDefault(
                        sipDevice.getName(), cn.hutool.core.util.StrUtil.blankToDefault(sipDevice.getDeviceName(), deviceId)));
            }
            log.warn("[SIP服务] 设备{}不在数据库但命中缓存，已用缓存配置补齐必填字段后落库", deviceId);
        }

        String xmlContent = this.sipUtils.getXmlContent(request);

        // 存储设备发过来的信息
        device.setHost(evtExt.getRemoteIpAddress());
        int port = this.sipUtils.getPort(evtExt);
        device.setPort(port);
        device.setTransport(this.sipUtils.getTransportProtocol(request));
        device.setSyncTime(new Date());

        this.sipUtils.getDeviceInfo(xmlContent, device);

        StaticLog.info("存储device：{}", device.toString());
        this.deviceService.createDevice(device);
        // 给设备发送200消息
        this.sipSenderService.sendOKMessage(evtExt);

        this.channelService.updateChannelStatus(device.getId(), StatusEnum.offline);

        log.warn("发送catalog获取目录");
        // 发完之后，要发送catalog消息 获取设备目录
        this.sipRequestSender.sendCatalog(this.sipCacheService.getSipDevice(deviceId));
        log.warn("订阅catalog获取目录");
        this.sipRequestSender.sendCancelCatalogSubscribe(sipDevice);
        this.sipRequestSender.sendCatalogSubscribe(sipDevice);
    }
}
