package org.sugar.media.sipserver.sender;

import cn.hutool.core.lang.Console;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.log.StaticLog;
import jakarta.annotation.Resource;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.sugar.media.beans.gb.ChannelBean;
import org.sugar.media.beans.gb.DeviceBean;
import org.sugar.media.beans.gb.SsrcInfoBean;
import org.sugar.media.sipserver.SipServer;
import org.sugar.media.sipserver.manager.SsrcManager;
import org.sugar.media.sipserver.request.SipRequestService;
import org.sugar.media.sipserver.utils.SipLogRecorder;

import javax.sip.*;
import javax.sip.address.URI;
import javax.sip.header.*;
import javax.sip.message.Request;
import javax.sip.message.Response;

/**
 * Date:2024/12/12 15:12:31
 * Author：Tobin
 * Description: 发送sip请求
 */

@Slf4j
@Service
public class SipRequestSender {


    @Autowired
    private SipRequestService sipRequestService;


    @Resource
    private SsrcManager ssrcManager;

    @Resource
    private SipLogRecorder sipLogRecorder;

    // 发送catalog

    @SneakyThrows
    public void sendCatalog(DeviceBean deviceBean) {
        SipProvider sipProvider = SipServer.udpSipProvider();
        CallIdHeader newCallId = sipProvider.getNewCallId();



        Request catalog = this.sipRequestService.createCatalog(deviceBean, newCallId);

        sipProvider.sendRequest(catalog);
        sipLogRecorder.outgoingRequest(catalog, deviceBean.getDeviceId(), "下发目录查询");

    }


    // 发送device info

    @SneakyThrows
    public void sendDeviceInfo(DeviceBean deviceBean) {
        SipProvider sipProvider = SipServer.udpSipProvider();
        CallIdHeader newCallId = sipProvider.getNewCallId();

        Request deviceInfo = this.sipRequestService.createDeviceInfo(deviceBean, newCallId);

        Console.log(deviceInfo.getRequestURI().toString());
        sipProvider.sendRequest(deviceInfo);
        sipLogRecorder.outgoingRequest(deviceInfo, deviceBean.getDeviceId(), "下发设备信息查询");

    }


    // 发送 catalog订阅
    @SneakyThrows
    public void sendCatalogSubscribe(DeviceBean deviceBean) {
        SipProvider sipProvider = SipServer.udpSipProvider();
        CallIdHeader newCallId = sipProvider.getNewCallId();

        Request catalog = this.sipRequestService.createCatalogSubscribe(deviceBean, newCallId);

        sipProvider.sendRequest(catalog);
        sipLogRecorder.outgoingRequest(catalog, deviceBean.getDeviceId(), "下发目录订阅");
        log.info("发送{}，订阅", deviceBean.getDeviceId());


    }
    @SneakyThrows
    public void sendPtzControl(DeviceBean deviceBean,String ptzCmd) {
        SipProvider sipProvider = SipServer.udpSipProvider();
        CallIdHeader newCallId = sipProvider.getNewCallId();

        Request catalog = this.sipRequestService.createPTZ(deviceBean, newCallId,ptzCmd);

        sipProvider.sendRequest(catalog);
        sipLogRecorder.outgoingRequest(catalog, deviceBean.getDeviceId(), "下发云台控制: " + ptzCmd);
        log.info("发送{}，ptz", deviceBean.getDeviceId());


    }


    @SneakyThrows
    public void sendCancelCatalogSubscribe(DeviceBean deviceBean) {
        SipProvider sipProvider = SipServer.udpSipProvider();
        CallIdHeader newCallId = sipProvider.getNewCallId();

        Request catalog = this.sipRequestService.cancelCatalogSubscribe(deviceBean, newCallId);

        sipProvider.sendRequest(catalog);
        sipLogRecorder.outgoingRequest(catalog, deviceBean.getDeviceId(), "取消目录订阅");
        log.info("发送取消{}，订阅", deviceBean.getDeviceId());


    }


    @SneakyThrows
    public void sendInvite(DeviceBean deviceBean, ChannelBean channelBean, String ssrc) {

        SipProvider sipProvider = SipServer.udpSipProvider();
        CallIdHeader newCallId = sipProvider.getNewCallId();
        Request invite = this.sipRequestService.createInvite(deviceBean, channelBean, newCallId, ssrc);

        ViaHeader viaHeader = (ViaHeader)invite.getHeader(ViaHeader.NAME);
        Console.error("发送invite方式{}", viaHeader.getTransport());

        sipProvider.sendRequest(invite);
        sipLogRecorder.outgoingRequest(invite, deviceBean.getDeviceId(), "下发点播邀请");

    }


    /**
     * 给国标推流方（下级设备/下级平台）发送 BYE，通知其停止推流。
     *
     * <p>典型触发场景：ZLM 上报国标流无人观看（app=rtp），本平台关闭流的同时
     * 需要通过 SIP dialog 下发 BYE，否则下级会一直推流。</p>
     *
     * <p>注意：无论 BYE 是否发送成功，finally 都会释放 SSRC 会话。
     * 因为 zlib 已经决定关闭流，即使 BYE 发送失败也不应保留会话，
     * 否则下次点播会因为残留会话而复用一个不存在的流。</p>
     */
    @SneakyThrows
    public void sendBye(SsrcInfoBean ssrcInfoBean) {
        if (ssrcInfoBean == null) {
            log.warn("[国标停流] ssrcInfoBean 为空，跳过 BYE 下发");
            return;
        }
        try {
            Dialog dialog = ssrcInfoBean.getDialog();
            if (dialog == null) {
                // 会话未建立 dialog（例如点流尚未收到 200 OK）时无法构造 BYE，
                // 直接跳过发送，但仍会走 finally 释放会话。
                log.warn("[国标停流] dialog 为空，无法下发 BYE: channelCode={}, ssrc={}, device={}:{}",
                        ssrcInfoBean.getChannelCode(), ssrcInfoBean.getSsrc(),
                        ssrcInfoBean.getDeviceHost(), ssrcInfoBean.getDevicePort());
                return;
            }
            Request byeRequest = dialog.createRequest(Request.BYE);
            log.info("[国标停流] >>> 下发 BYE: channelCode={}, ssrc={}, device={}:{}, bye={}",
                    ssrcInfoBean.getChannelCode(), ssrcInfoBean.getSsrc(),
                    ssrcInfoBean.getDeviceHost(), ssrcInfoBean.getDevicePort(), byeRequest);
            ClientTransaction clientTransaction = SipServer.udpSipProvider().getNewClientTransaction(byeRequest);
            dialog.sendRequest(clientTransaction);
            sipLogRecorder.outgoingRequest(byeRequest, null, "国标无人观看-下发 BYE 停止推流");
            log.info("[国标停流] BYE 已下发: channelCode={}, ssrc={}", ssrcInfoBean.getChannelCode(), ssrcInfoBean.getSsrc());
        } catch (Exception e) {
            log.error("[国标停流] 下发 BYE 失败: channelCode={}, ssrc={}",
                    ssrcInfoBean.getChannelCode(), ssrcInfoBean.getSsrc(), e);
        } finally {
            // 流已被 ZLM 关闭，无论 BYE 是否成功都清理会话，避免残留会话导致下次点播复用空流
            this.ssrcManager.releaseSsrc(ssrcInfoBean.getSsrc(), ssrcInfoBean.getChannelCode());
        }
    }

    /**
     * 按通道编码查找会话并下发 BYE（兼容旧调用方）。
     */
    public void sendBye(String channelCode) {
        SsrcInfoBean ssrcInfoBean = this.ssrcManager.getSsrcByCode(channelCode);
        if (ObjectUtil.isEmpty(ssrcInfoBean)) {
            log.warn("[国标停流] 按通道编码未找到点流会话，跳过 BYE: channelCode={}", channelCode);
            return;
        }
        this.sendBye(ssrcInfoBean);
    }



}
