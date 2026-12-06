package org.sugar.media.sipclient;

import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.XmlUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.sugar.media.model.gb.GbPlatformChannelModel;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.repository.gb.GbPlatformChannelRepo;
import org.sugar.media.sipserver.SipServer;
import org.sugar.media.sipserver.utils.SipLogRecorder;
import org.sugar.media.sipserver.utils.SipUtils;
import org.w3c.dom.Document;

import javax.sip.ClientTransaction;
import javax.sip.ListeningPoint;
import javax.sip.SipProvider;
import javax.sip.address.Address;
import javax.sip.address.AddressFactory;
import javax.sip.address.SipURI;
import javax.sip.header.*;
import javax.sip.message.MessageFactory;
import javax.sip.message.Request;
import javax.xml.xpath.XPathConstants;
import java.nio.charset.Charset;
import java.util.List;

/**
 * Date:2026/09/12 12:45:31
 * Author：Tobin
 * Description:
 */

@Slf4j
@Component
public class GbPlatformCatalog {

    @Resource
    private SipUtils sipUtils;

    @Resource
    private GbPlatformManager gbPlatformManager;

    @Resource
    private GbPlatformChannelRepo gbPlatformChannelRepo;

    @Resource
    private SipLogRecorder sipLogRecorder;

    public void catalogResponse(
            Request request) throws Exception {

        // 通过device id查找session

        String deviceId = this.getDeviceId(request);

        if (ObjectUtil.isEmpty(deviceId)) return;


        GbPlatformSession session = this.gbPlatformManager.getSessionByDeviceId(deviceId);

        if (ObjectUtil.isEmpty(session)) {
            log.error("未找到session:{}", request.getContent());
            return;
        }

        log.debug("找到上级平台会话: platform={}, deviceId={}",
                session.getPlatform().getPlatformId(), deviceId);
        sipLogRecorder.platform(session.getPlatform(), "IN", "MESSAGE", "收到上级平台目录查询",
                null, "INFO", request.toString(), null);

        SipProvider sipProvider = SipServer.udpSipProvider();

        AddressFactory addressFactory =
                SipServer.getSipFactory().createAddressFactory();

        HeaderFactory headerFactory =
                SipServer.getSipFactory().createHeaderFactory();

        MessageFactory messageFactory =
                SipServer.getSipFactory().createMessageFactory();

        // =========================
        // 1. 从对方 Query 中获取 SN
        // =========================

        String xmlContent = sipUtils.getXmlContent(
                request.getRawContent()
        );

        Document document = XmlUtil.parseXml(xmlContent);

        String sn = Convert.toStr(
                XmlUtil.getByXPath(
                        "//Query/SN",
                        document,
                        XPathConstants.STRING
                )
        );

        // =========================
        // 2. 构造 Catalog XML（真实共享通道）
        // =========================

        GbPlatformModel platform = session.getPlatform();

        // 只返回当前租户、当前上级平台已共享且启用的通道，避免跨租户/跨平台泄露
        List<GbPlatformChannelModel> channels =
                this.gbPlatformChannelRepo.findByPlatformIdAndTenantIdAndEnabledTrue(
                        platform.getId(), platform.getTenantId()
                );

        StringBuilder xmlBuilder = new StringBuilder();
        xmlBuilder.append("<?xml version=\"1.0\" encoding=\"GB2312\"?>\n")
                .append("<Response>\n")
                .append("  <CmdType>Catalog</CmdType>\n")
                .append("  <SN>").append(text(sn, "")).append("</SN>\n")
                // 响应中的 DeviceID 是响应者（本平台注册编号），不是上级平台编号
                .append("  <DeviceID>").append(text(platform.getDeviceId(), "")).append("</DeviceID>\n")
                .append("  <SumNum>").append(channels.size()).append("</SumNum>\n")
                .append("  <DeviceList Num=\"").append(channels.size()).append("\">\n");

        for (GbPlatformChannelModel channel : channels) {
            appendCatalogItem(xmlBuilder, channel, platform.getDeviceId(), platform.getDomain());
        }

        xmlBuilder.append("  </DeviceList>\n")
                .append("</Response>");

        String xml = xmlBuilder.toString();

        log.info("构造Catalog目录: platform={}, tenantId={}, channelCount={}",
                platform.getPlatformId(), platform.getTenantId(), channels.size());

        // =========================
        // 3. Request-URI
        // =========================

        SipURI requestUri = addressFactory.createSipURI(
                session.getPlatform().getPlatformId(),
                session.getPlatform().getServerIp()
        );

        requestUri.setPort(
                session.getPlatform().getServerPort()
        );

        // =========================
        // 4. From / To
        // =========================
        //
        // 收到：
        //
        // From = Server
        // To   = Client
        //
        // 回复：
        //
        // From = Client
        // To   = Server
        //

        FromHeader requestFrom =
                (FromHeader) request.getHeader(FromHeader.NAME);

        ToHeader requestTo =
                (ToHeader) request.getHeader(ToHeader.NAME);

        FromHeader fromHeader =
                headerFactory.createFromHeader(
                        requestTo.getAddress(),
                        "media-client"
                );

        ToHeader toHeader =
                headerFactory.createToHeader(
                        requestFrom.getAddress(),
                        null
                );

        // =========================
        // 5. Via + rport
        // =========================

        ListeningPoint listeningPoint =
                sipProvider.getListeningPoint(ListeningPoint.UDP);

        ViaHeader viaHeader =
                headerFactory.createViaHeader(
                        listeningPoint.getIPAddress(),
                        listeningPoint.getPort(),
                        ListeningPoint.UDP,
                        null
                );

        // 添加 rport
        viaHeader.setRPort();

        // =========================
        // 6. MESSAGE
        // =========================

        Request messageRequest =
                messageFactory.createRequest(
                        requestUri,
                        Request.MESSAGE,
                        sipProvider.getNewCallId(),
                        headerFactory.createCSeqHeader(
                                session.nextCSeq(),
                                Request.MESSAGE
                        ),
                        fromHeader,
                        toHeader,
                        java.util.List.of(viaHeader),
                        headerFactory.createMaxForwardsHeader(70)
                );

        // =========================
        // 7. XML Content
        // =========================

        ContentTypeHeader contentTypeHeader =
                headerFactory.createContentTypeHeader(
                        "Application",
                        "MANSCDP+xml"
                );

        byte[] xmlBytes = xml.getBytes(
                Charset.forName("GB2312")
        );


        messageRequest.setContent(
                xmlBytes,
                contentTypeHeader
        );

        // =========================
        // 8. 发送
        // =========================

        ClientTransaction transaction =
                sipProvider.getNewClientTransaction(
                        messageRequest
                );

        transaction.sendRequest();

        log.info(
                "发送Catalog Response: platform={}, deviceId={}, sn={}",
                session.getPlatform().getPlatformId(),
                deviceId,
                sn
        );
    }

    /**
     * 单个共享通道 -> 目录 Item，字段缺失时给出国标默认值而不是测试数据。
     */
    private void appendCatalogItem(StringBuilder sb, GbPlatformChannelModel channel,
                                   String parentId, String domain) {
        String civilCode = channel.getCivilCode();
        if (StrUtil.isBlank(civilCode) && StrUtil.isNumeric(domain) && domain.length() >= 8) {
            civilCode = domain.substring(0, 8);
        }

        sb.append("    <Item>\n")
                .append("      <DeviceID>").append(text(channel.getChannelCode(), "")).append("</DeviceID>\n")
                .append("      <Name>").append(text(channel.getChannelName(), channel.getChannelCode())).append("</Name>\n")
                .append("      <Manufacturer>").append(text(channel.getManufacturer(), "")).append("</Manufacturer>\n")
                .append("      <Model>").append(text(channel.getModel(), "")).append("</Model>\n")
                .append("      <Owner>").append(text(channel.getOwner(), "")).append("</Owner>\n")
                .append("      <CivilCode>").append(text(civilCode, "")).append("</CivilCode>\n")
                .append("      <Address>").append(text(channel.getAddress(), "")).append("</Address>\n");

        if (StrUtil.isNotBlank(channel.getLng())) {
            sb.append("      <Longitude>").append(text(channel.getLng(), "")).append("</Longitude>\n");
        }
        if (StrUtil.isNotBlank(channel.getLat())) {
            sb.append("      <Latitude>").append(text(channel.getLat(), "")).append("</Latitude>\n");
        }

        sb.append("      <Parental>1</Parental>\n")
                .append("      <ParentID>").append(text(parentId, "")).append("</ParentID>\n")
                .append("      <SafetyWay>").append(number(channel.getSafetyWay(), 0)).append("</SafetyWay>\n")
                .append("      <RegisterWay>").append(number(channel.getRegisterWay(), 1)).append("</RegisterWay>\n")
                .append("      <Secrecy>").append(number(channel.getSecrecy(), 0)).append("</Secrecy>\n")
                .append("      <Status>ON</Status>\n")
                .append("    </Item>\n");
    }

    private String text(String value, String defaultValue) {
        String v = StrUtil.isBlank(value) ? defaultValue : value;
        if (v == null) {
            return "";
        }
        return v.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    private String number(Integer value, int defaultValue) {
        return value == null ? String.valueOf(defaultValue) : String.valueOf(value);
    }

    private String getDeviceId(Request request) {

        byte[] content = request.getRawContent();


        String xml = new String(content, java.nio.charset.Charset.forName("GB2312"));

        return XmlUtil.getByXPath("//Query/DeviceID", XmlUtil.parseXml(xml), javax.xml.xpath.XPathConstants.STRING).toString();
    }
}
