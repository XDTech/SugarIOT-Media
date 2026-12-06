package org.sugar.media.sipserver;

import cn.hutool.core.lang.Console;
import cn.hutool.core.util.ObjectUtil;
import gov.nist.javax.sip.RequestEventExt;
import gov.nist.javax.sip.ResponseEventExt;
import gov.nist.javax.sip.header.WWWAuthenticate;
import gov.nist.javax.sip.message.SIPMessage;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.sugar.media.sipclient.GbPlatformManager;
import org.sugar.media.sipclient.GbPlatformRegister;
import org.sugar.media.sipclient.GbPlatformSession;
import org.sugar.media.sipserver.response.ProcessInviteResponse;
import org.sugar.media.sipserver.sender.SipRequestSender;
import org.sugar.media.sipserver.sender.SipSenderService;
import org.sugar.media.sipserver.strategy.signal.SipSignalProcessor;
import org.sugar.media.sipserver.utils.SipUtils;

import javax.sip.*;
import javax.sip.header.CSeqHeader;
import javax.sip.header.CallIdHeader;
import javax.sip.header.Header;
import javax.sip.header.WWWAuthenticateHeader;
import javax.sip.message.Request;
import javax.sip.message.Response;

/**
 * Date:2024/12/08 21:48:45
 * Author：Tobin
 * Description:
 */


/**
 * 收到的消息
 */
@Slf4j
@Component
public class SipEventListener implements SipListener {

    @Autowired
    private SipUtils sipUtils;
    /**
     * 策略模式
     */
    @Resource
    private SipSignalProcessor sipSignalProcessor;


    @Resource
    private SipSenderService sipSenderService;

    @Resource
    private SipRequestSender sipRequestSender;

    @Resource
    private GbPlatformManager gbPlatformManager;

    @Resource
    private GbPlatformRegister gbPlatformRegister;


    @Resource
    private ProcessInviteResponse processInviteResponse;


    /**
     * 收到设备的请求
     *
     * @param requestEvent -
     *                     requestEvent fired from the SipProvider to the SipListener
     *                     representing a Request received from the network.
     */
    @Override
    public void processRequest(RequestEvent requestEvent) {
        try {
            //log.warn("处理：{}", requestEvent.getRequest().getMethod());
            RequestEventExt evtExt = (RequestEventExt) requestEvent;
//      evtExt.getServerTransaction().;

            SIPMessage sipMessage = (SIPMessage) evtExt.getRequest();

            this.sipSignalProcessor.processRequest(evtExt);
        } catch (Exception e) {
            e.printStackTrace();
        }


    }


    /**
     * 收到服务的响应
     *
     * @param responseEvent -
     *                      the responseEvent fired from the SipProvider to the
     *                      SipListener representing a Response received from the network.
     */
    @Override
    public void processResponse(ResponseEvent responseEvent) {
        try {
            log.info("对方返回的响应");
            Response response = responseEvent.getResponse();
            int status = response.getStatusCode();
            // Success
            if (((status >= Response.OK) && (status < Response.MULTIPLE_CHOICES)) || status == Response.UNAUTHORIZED) {
                CSeqHeader cseqHeader = (CSeqHeader) responseEvent.getResponse().getHeader(CSeqHeader.NAME);
                String method = cseqHeader.getMethod();
                log.info("response method:" + method);
                if (method.equals("INVITE")) {
                    // 回复ack
                    this.processInviteResponse.ProcessEvent(responseEvent);

                }
                
                // 处理注册消息
                if (method.equals(Request.REGISTER)) {
                    // 回复带auth的register

                    CallIdHeader callIdHeader = (CallIdHeader) response.getHeader(CallIdHeader.NAME);

                    if (callIdHeader == null) {
                        return;
                    }

                    String callId = callIdHeader.getCallId();


                    // 根据 Call-ID 找到对应平台
                    GbPlatformSession session = gbPlatformManager.getSessionByCallId(callId);

                    if (session == null) {

                        log.warn("找不到 REGISTER 对应 Session: callId={}", callId);

                        return;
                    }
                    Header header = response.getHeader(WWWAuthenticateHeader.NAME);

                    if (header == null) {
                        log.info("注册成功");
                        session.setRegistered(true);
                        return;
                    }

                    WWWAuthenticateHeader authHeader = (WWWAuthenticateHeader) header;

                    String realm = authHeader.getRealm();
                    String nonce = authHeader.getNonce();

                    log.info("realm = {}", realm);
                    log.info("nonce = {}", nonce);

                    session.setRealm(realm);
                    session.setNonce(nonce);
                    log.info("收到 REGISTER 401: platform={}, callId={}", session.getPlatform().getPlatformId(), callId);


                    this.gbPlatformRegister.registerWithAuth(session);

                }


            } else if ((status >= Response.TRYING) && (status < Response.OK)) {
                // 增加其它无需回复的响应，如101、180等
                log.info("status:" + status);
            } else {
                log.warn("接收到失败的response响应！status：" + status + ",message:" + response.getReasonPhrase());
                if (responseEvent.getDialog() != null) {
                    responseEvent.getDialog().delete();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();

        }

    }

    @Override
    public void processTimeout(TimeoutEvent timeoutEvent) {

        log.warn("sip 超时");

    }

    @Override
    public void processIOException(IOExceptionEvent ioExceptionEvent) {
        log.warn("sip IO异常,{}", ioExceptionEvent.getHost());
    }

    @Override
    public void processTransactionTerminated(TransactionTerminatedEvent event) {
        log.warn("事务终止: {}", event.isServerTransaction() ? "服务器事务" : "客户端事务");
        if (event.getServerTransaction() != null) {
            log.warn("终止事务 ID: {}", event.getServerTransaction().getBranchId());
        }
    }

    @Override
    public void processDialogTerminated(DialogTerminatedEvent dialogTerminatedEvent) {

        log.info("sip:事务中断:{}", dialogTerminatedEvent.getDialog().getDialogId());
    }


}
