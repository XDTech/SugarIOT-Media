package org.sugar.media.sipclient;

import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.sugar.media.enums.GbPlatformChannelPushEvent;
import org.sugar.media.enums.GbPushStatusEnum;
import org.sugar.media.model.gb.GbPlatformChannelModel;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.repository.gb.GbPlatformChannelRepo;
import org.sugar.media.repository.gb.GbPlatformRepo;
import org.sugar.media.sipserver.SipServer;
import org.sugar.media.sipserver.utils.SipLogRecorder;

import javax.sip.ClientTransaction;
import javax.sip.ListeningPoint;
import javax.sip.SipProvider;
import javax.sip.address.AddressFactory;
import javax.sip.address.SipURI;
import javax.sip.header.*;
import javax.sip.message.MessageFactory;
import javax.sip.message.Request;
import java.nio.charset.Charset;
import java.util.Collection;
import java.util.Date;
import java.util.List;

/**
 * 向上级平台推送目录变更通知（Catalog Notify / MANSCDP+xml）。
 *
 * 上级平台离线时不发送，仅由调用方把共享关系标记为 PENDING / DELETING，
 * 待其注册成功后由 {@link #resyncPending(Long)} 补发。
 */
@Slf4j
@Component
public class GbPlatformCatalogPush {

    @Resource
    private GbPlatformManager gbPlatformManager;
    @Resource
    private GbPlatformRepo gbPlatformRepo;
    @Resource
    private GbPlatformChannelRepo gbPlatformChannelRepo;
    @Resource
    private SipLogRecorder sipLogRecorder;

    /**
     * 推送一批目录变更。返回是否全部成功。
     */
    public boolean push(GbPlatformModel platform, GbPlatformChannelPushEvent event,
                        List<GbPlatformChannelModel> channels) {
        if (platform == null || channels == null || channels.isEmpty()) {
            return false;
        }

        GbPlatformSession session = gbPlatformManager.getSession(platform.getId());
        if (session == null || !session.isRegistered()) {
            log.info("上级平台离线，目录变更标记待推送: platform={}, event={}, count={}",
                    platform.getPlatformId(), event, channels.size());
            return false;
        }

        try {
            String xml = buildNotifyXml(platform, event, channels, session.nextKeepaliveSn());
            sendMessage(session, xml);
            log.info("已推送目录通知: platform={}, event={}, count={}",
                    platform.getPlatformId(), event, channels.size());
            sipLogRecorder.platform(platform, "OUT", "MESSAGE",
                    "目录通知(" + event.name() + "), " + channels.size() + "个通道",
                    null, "SUCCESS", xml, null);
            return true;
        } catch (Exception e) {
            log.error("推送目录通知失败: platform={}, event={}", platform.getPlatformId(), event, e);
            sipLogRecorder.platform(platform, "OUT", "MESSAGE",
                    "目录通知推送失败(" + event.name() + "): " + e.getMessage(),
                    null, "FAIL", e.toString(), null);
            return false;
        }
    }

    /**
     * 上级平台注册成功后调用：补发该平台所有待推送/待删除的目录变更。
     */
    public void resyncPending(Long platformId) {
        GbPlatformModel platform = gbPlatformRepo.findById(platformId).orElse(null);
        if (platform == null) {
            return;
        }
        GbPlatformSession session = gbPlatformManager.getSession(platformId);
        if (session == null || !session.isRegistered()) {
            return;
        }

        // 待删除的共享关系：DELETING 状态下记录仍保留，按 DEL 推送
        List<GbPlatformChannelModel> deleting =
                gbPlatformChannelRepo.findByPlatformIdAndTenantIdAndPushStatus(
                        platformId, platform.getTenantId(), GbPushStatusEnum.DELETING);
        if (!deleting.isEmpty()) {
            if (push(platform, GbPlatformChannelPushEvent.DEL, deleting)) {
                // 推送成功后物理删除
                gbPlatformChannelRepo.deleteAll(deleting);
            }
        }

        // 待推送 / 推送失败的共享关系：按 ADD 推送
        List<GbPlatformChannelModel> pending =
                gbPlatformChannelRepo.findByPlatformIdAndTenantIdAndPushStatusIn(
                        platformId, platform.getTenantId(),
                        List.of(GbPushStatusEnum.PENDING, GbPushStatusEnum.FAILED));
        if (!pending.isEmpty()) {
            if (push(platform, GbPlatformChannelPushEvent.ADD, pending)) {
                markPushed(pending);
            }
        }
    }

    public void markPushed(Collection<GbPlatformChannelModel> channels) {
        if (channels == null) {
            return;
        }
        for (GbPlatformChannelModel c : channels) {
            c.setPushStatus(GbPushStatusEnum.SUCCESS);
            c.setLastPushTime(new Date());
            c.setPushError(null);
        }
        gbPlatformChannelRepo.saveAll(channels);
    }

    public void markFailed(Collection<GbPlatformChannelModel> channels, String error) {
        if (channels == null) {
            return;
        }
        for (GbPlatformChannelModel c : channels) {
            c.setPushStatus(GbPushStatusEnum.FAILED);
            c.setPushError(StrUtil.maxLength(error, 500));
        }
        gbPlatformChannelRepo.saveAll(channels);
    }

    // ==================== 内部实现 ====================

    private void sendMessage(GbPlatformSession session, String xml) throws Exception {
        SipProvider provider = SipServer.udpSipProvider();
        if (provider == null) {
            throw new IllegalStateException("SIP UDP Provider 尚未启动");
        }

        GbPlatformModel platform = session.getPlatform();
        AddressFactory addressFactory = SipServer.getSipFactory().createAddressFactory();
        HeaderFactory headerFactory = SipServer.getSipFactory().createHeaderFactory();
        MessageFactory messageFactory = SipServer.getSipFactory().createMessageFactory();

        String requestUri = StrUtil.format("sip:{}@{}:{}",
                platform.getPlatformId(), platform.getServerIp(), platform.getServerPort());
        SipURI sipUri = (SipURI) addressFactory.createURI(requestUri);

        FromHeader fromHeader = headerFactory.createFromHeader(
                addressFactory.createAddress(StrUtil.format("<sip:{}@{}>",
                        platform.getDeviceId(), platform.getDomain())),
                "media-client");
        ToHeader toHeader = headerFactory.createToHeader(
                addressFactory.createAddress(StrUtil.format("<sip:{}@{}>",
                        platform.getPlatformId(), platform.getDomain())),
                null);

        ListeningPoint lp = provider.getListeningPoint(ListeningPoint.UDP);
        ViaHeader viaHeader = headerFactory.createViaHeader(
                lp.getIPAddress(), lp.getPort(), ListeningPoint.UDP, null);
        viaHeader.setRPort();

        Request request = messageFactory.createRequest(
                sipUri, Request.MESSAGE,
                provider.getNewCallId(),
                headerFactory.createCSeqHeader(session.nextCSeq(), Request.MESSAGE),
                fromHeader, toHeader, List.of(viaHeader),
                headerFactory.createMaxForwardsHeader(70));

        ContentTypeHeader contentType = headerFactory.createContentTypeHeader(
                "Application", "MANSCDP+xml");
        request.setContent(xml.getBytes(Charset.forName("GB2312")), contentType);

        ClientTransaction transaction = provider.getNewClientTransaction(request);
        transaction.sendRequest();
    }

    private String buildNotifyXml(GbPlatformModel platform, GbPlatformChannelPushEvent event,
                                  List<GbPlatformChannelModel> channels, long sn) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"GB2312\"?>\n")
                .append("<Notify>\n")
                .append("  <CmdType>Catalog</CmdType>\n")
                .append("  <SN>").append(sn).append("</SN>\n")
                .append("  <DeviceID>").append(escape(platform.getDeviceId())).append("</DeviceID>\n")
                .append("  <DeviceList Num=\"").append(channels.size()).append("\">\n");
        for (GbPlatformChannelModel c : channels) {
            sb.append("    <Item>\n")
                    .append("      <DeviceID>").append(escape(c.getChannelCode())).append("</DeviceID>\n")
                    .append("      <Name>").append(escape(StrUtil.blankToDefault(c.getChannelName(), c.getChannelCode()))).append("</Name>\n")
                    .append("      <Event>").append(event.name()).append("</Event>\n")
                    .append("      <Manufacturer>").append(escape(c.getManufacturer())).append("</Manufacturer>\n")
                    .append("      <Model>").append(escape(c.getModel())).append("</Model>\n")
                    .append("      <Owner>").append(escape(c.getOwner())).append("</Owner>\n")
                    .append("      <CivilCode>").append(escape(c.getCivilCode())).append("</CivilCode>\n")
                    .append("      <Address>").append(escape(c.getAddress())).append("</Address>\n")
                    .append("      <Parental>1</Parental>\n")
                    .append("      <ParentID>").append(escape(platform.getDeviceId())).append("</ParentID>\n")
                    .append("      <SafetyWay>").append(c.getSafetyWay() == null ? 0 : c.getSafetyWay()).append("</SafetyWay>\n")
                    .append("      <RegisterWay>").append(c.getRegisterWay() == null ? 1 : c.getRegisterWay()).append("</RegisterWay>\n")
                    .append("      <Secrecy>").append(c.getSecrecy() == null ? 0 : c.getSecrecy()).append("</Secrecy>\n")
                    .append("      <Status>").append(event == GbPlatformChannelPushEvent.DEL ? "OFF" : "ON").append("</Status>\n")
                    .append("    </Item>\n");
        }
        sb.append("  </DeviceList>\n")
                .append("</Notify>");
        return sb.toString();
    }

    private String escape(String value) {
        String v = value == null ? "" : value;
        return v.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
