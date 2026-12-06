package org.sugar.media.sipserver.strategy.signal;

import cn.hutool.core.lang.Console;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import gov.nist.javax.sip.RequestEventExt;
import gov.nist.javax.sip.message.SIPRequest;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.sugar.media.sipclient.GbPlatformCatalog;
import org.sugar.media.sipclient.GbPlatformDeviceInfo;
import org.sugar.media.sipclient.GbPlatformManager;
import org.sugar.media.sipclient.GbPlatformSession;
import org.sugar.media.sipserver.strategy.cmd.SipCmdProcessor;
import org.sugar.media.sipserver.utils.SipUtils;

import javax.sip.header.CallIdHeader;

/**
 * Date:2024/12/10 11:01:35
 * Author：Tobin
 * Description: message 消息处理类
 */

@Component
@SipSignal("MESSAGE")
public class MessageEventService implements SipSignalHandler {

    @Autowired
    private SipUtils sipUtils;

    @Resource
    private SipCmdProcessor sipCmdProcessor;

    @Resource
    private GbPlatformManager gbPlatformManager;

    @Resource
    private GbPlatformDeviceInfo gbPlatformDeviceInfo;

    @Resource
    private GbPlatformCatalog gbPlatformCatalog;

    @Override
    public void processMessage(RequestEventExt evtExt) {

        Console.log(evtExt.getRequest());
        try {

            String xmlContent = this.sipUtils.getXmlContent(evtExt.getRequest().getRawContent());
            if (ObjectUtil.isEmpty(xmlContent)) return;

            String cmdType = this.sipUtils.getCmdType(xmlContent);


            if (StrUtil.isEmpty(cmdType)) {
                // 如果是空，说明是平台作为客户端收到的查询命令
                Console.log("[SIP服务]：解析client cmd");

                String clientCmdType = this.sipUtils.getClientCmdType(xmlContent);


                switch (clientCmdType) {
                    case "DeviceInfo" -> {
                        this.gbPlatformDeviceInfo.deviceInfoResponse(evtExt.getRequest());
                    }
                    case "Catalog" -> {
                        Console.log("[SIP服务] Catalog:{}", evtExt.getRequest());
                        this.gbPlatformCatalog.catalogResponse(evtExt.getRequest());
                    }

                }


            } else {
                Console.log("[SIP服务]：解析server cmd");
                this.sipCmdProcessor.processCmdType(cmdType, evtExt);
            }


        } catch (Exception e) {
            e.printStackTrace();
        }


    }
}
