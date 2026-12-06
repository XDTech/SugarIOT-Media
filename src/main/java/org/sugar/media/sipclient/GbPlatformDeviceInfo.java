package org.sugar.media.sipclient;

import cn.hutool.core.lang.Console;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.XmlUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.sugar.media.sipserver.SipServer;

import javax.sip.ClientTransaction;
import javax.sip.ListeningPoint;
import javax.sip.SipProvider;
import javax.sip.address.Address;
import javax.sip.address.AddressFactory;
import javax.sip.address.SipURI;
import javax.sip.header.*;
import javax.sip.message.Request;
import javax.sip.message.MessageFactory;
import java.nio.charset.Charset;


/**
 * Date:2026/09/12 11:05:29
 * Author：Tobin
 * Description:
 */
@Slf4j
@Component
public class GbPlatformDeviceInfo {

    @Resource
    private GbPlatformManager gbPlatformManager;

    public void deviceInfoResponse(Request request) throws Exception {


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

        // 对方 Query 中的 SN
        String sn = getSn(request);

        String xml = """
                <?xml version="1.0" encoding="GB2312"?>
                <Response>
                    <CmdType>DeviceInfo</CmdType>
                    <SN>%s</SN>
                    <DeviceID>%s</DeviceID>
                    <DeviceName>%s</DeviceName>
                    <Result>OK</Result>
                </Response>
                """.formatted(sn, session.getPlatform().getDeviceId(), session.getPlatform().getDeviceId());

        Request responseRequest = createMessageRequest(session, request,xml);



        ClientTransaction transaction = sipProvider.getNewClientTransaction(responseRequest);

        transaction.sendRequest();

        log.info("发送DeviceInfo Response: platform={}, deviceId={}, sn={}", session.getPlatform().getPlatformId(), session.getPlatform().getDeviceId(), sn);
    }

    private Request createMessageRequest(GbPlatformSession session, Request request, String xml) throws Exception {

        SipProvider sipProvider = SipServer.udpSipProvider();

        AddressFactory addressFactory = SipServer.getSipFactory().createAddressFactory();

        HeaderFactory headerFactory = SipServer.getSipFactory().createHeaderFactory();

        MessageFactory messageFactory = SipServer.getSipFactory().createMessageFactory();


        FromHeader requestFrom = (FromHeader) request.getHeader(FromHeader.NAME);

        ToHeader requestTo = (ToHeader) request.getHeader(ToHeader.NAME);


        // 对方平台地址
        SipURI requestUri = addressFactory.createSipURI(null, session.getPlatform().getServerIp());

        requestUri.setPort(session.getPlatform().getServerPort());

        ViaHeader viaHeader = headerFactory.createViaHeader(sipProvider.getListeningPoint(ListeningPoint.UDP).getIPAddress(), sipProvider.getListeningPoint(ListeningPoint.UDP).getPort(), ListeningPoint.UDP, null);

        viaHeader.setRPort();

        FromHeader fromHeader = headerFactory.createFromHeader(requestTo.getAddress(), "media-client");

        ToHeader toHeader = headerFactory.createToHeader(requestFrom.getAddress(), null);
        Request messageRequest = messageFactory.createRequest(requestUri, Request.MESSAGE, sipProvider.getNewCallId(), headerFactory.createCSeqHeader(session.nextCSeq(), Request.MESSAGE), fromHeader, toHeader, java.util.List.of(viaHeader), headerFactory.createMaxForwardsHeader(70));

        ContentTypeHeader contentType = headerFactory.createContentTypeHeader("Application", "MANSCDP+xml");

        byte[] xmlBytes = xml.getBytes(Charset.forName("GB2312"));
        messageRequest.setContent(xmlBytes, contentType);

        return messageRequest;
    }

    private String getSn(Request request) {

        Object content = request.getContent();

        if (!(content instanceof byte[] bytes)) {
            return "1";
        }

        String xml = new String(bytes, java.nio.charset.Charset.forName("GB2312"));

        return XmlUtil.getByXPath("//Query/SN", XmlUtil.parseXml(xml), javax.xml.xpath.XPathConstants.STRING).toString();
    }


    private String getDeviceId(Request request) {

        byte[] content = request.getRawContent();


        String xml = new String(content, java.nio.charset.Charset.forName("GB2312"));

        return XmlUtil.getByXPath("//Query/DeviceID", XmlUtil.parseXml(xml), javax.xml.xpath.XPathConstants.STRING).toString();
    }
}
