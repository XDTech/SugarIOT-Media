package org.sugar.media.sipclient;

import cn.hutool.core.convert.Convert;
import cn.hutool.core.lang.Console;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.XmlUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.sugar.media.sipserver.SipServer;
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

        Console.log("找到session");


        Console.log(this.getDeviceId(request));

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
        // 2. 构造 Catalog XML
        // =========================

        String xml = """
            <?xml version="1.0" encoding="GB2312"?>
            <Response>
                <CmdType>Catalog</CmdType>
                <SN>%s</SN>
                <DeviceID>%s</DeviceID>
                <SumNum>1</SumNum>
                <DeviceList Num="1">
                    <Item>
                        <DeviceID>%s</DeviceID>
                        <Name>%s</Name>
                        <Manufacturer>SugarMedia</Manufacturer>
                        <Model>IPC</Model>
                        <Owner>admin</Owner>
                        <CivilCode>4402000000</CivilCode>
                        <Address>测试地址</Address>
                        <Parental>0</Parental>
                        <SafetyWay>0</SafetyWay>
                        <RegisterWay>1</RegisterWay>
                        <Secrecy>0</Secrecy>
                        <Status>ON</Status>
                    </Item>
                </DeviceList>
            </Response>
            """.formatted(
                sn,
                session.getPlatform().getPlatformId(),
                "10000000001321111111",
                session.getPlatform().getPlatformId()
        );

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

    private String getDeviceId(Request request) {

        byte[] content = request.getRawContent();


        String xml = new String(content, java.nio.charset.Charset.forName("GB2312"));

        return XmlUtil.getByXPath("//Query/DeviceID", XmlUtil.parseXml(xml), javax.xml.xpath.XPathConstants.STRING).toString();
    }
}
