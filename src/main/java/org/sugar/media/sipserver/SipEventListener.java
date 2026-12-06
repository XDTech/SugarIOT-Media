package org.sugar.media.sipserver;

import cn.hutool.core.lang.Console;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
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
import org.sugar.media.sipserver.utils.SipLogRecorder;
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

    @Resource
    private org.sugar.media.sipclient.GbPlatformCatalogPush gbPlatformCatalogPush;

    @Resource
    private SipLogRecorder sipLogRecorder;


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

            CSeqHeader cseqHeader = (CSeqHeader) response.getHeader(CSeqHeader.NAME);
            String method = cseqHeader == null ? null : cseqHeader.getMethod();
            log.info("response method: {}", method);

            // 统一记录收到的 SIP 响应（REGISTER 由级联平台分支按平台维度记录）
            if (!Request.REGISTER.equals(method)) {
                String responseEventText = StrUtil.isNotBlank(method)
                        ? method + " 响应 " + status + " " + response.getReasonPhrase()
                        : "响应 " + status + " " + response.getReasonPhrase();
                sipLogRecorder.incomingResponse(response, method, responseEventText);
            }

            // Success / 401（需要带认证重试）
            if (((status >= Response.OK) && (status < Response.MULTIPLE_CHOICES)) || status == Response.UNAUTHORIZED) {
                if (method != null && method.equals(Request.INVITE)) {
                    // 回复ack
                    this.processInviteResponse.ProcessEvent(responseEvent);
                }

                // 处理注册 / 注销消息
                if (method != null && method.equals(Request.REGISTER)) {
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

                    // 级联平台维度：记录 REGISTER 响应
                    sipLogRecorder.platformResponse(session.getPlatform(), method, status,
                            response.getReasonPhrase(), callId);

                    Header header = response.getHeader(WWWAuthenticateHeader.NAME);

                    if (header == null) {
                        if (session.isUnregistering()) {
                            // 注销的 200 OK：标记离线，不能被当作注册成功
                            session.setRegistered(false);
                            session.setUnregistering(false);
                            session.setLastKeepaliveTime(0);
                            session.setCallId(null);
                            gbPlatformManager.unbindCallId(callId);
                            log.info("注销成功: platform={}", session.getPlatform().getPlatformId());
                        } else {
                            session.setRegistered(true);
                            session.setLastRegisterTime(System.currentTimeMillis());
                            session.setLastRegisterError(null);
                            log.info("注册成功: platform={}", session.getPlatform().getPlatformId());
                            // 上级平台恢复连接：补发离线期间的目录新增/删除
                            try {
                                gbPlatformCatalogPush.resyncPending(session.getPlatform().getId());
                            } catch (Exception e) {
                                log.error("补发目录失败: platform={}", session.getPlatform().getPlatformId(), e);
                            }
                        }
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

                    if (session.isUnregistering()) {
                        this.gbPlatformRegister.unregisterWithAuth(session);
                    } else {
                        this.gbPlatformRegister.registerWithAuth(session);
                    }
                }

            } else if ((status >= Response.TRYING) && (status < Response.OK)) {
                // 增加其它无需回复的响应，如101、180等
                log.info("status:" + status);
            } else {
                log.warn("接收到失败的response响应！status：" + status + ",message:" + response.getReasonPhrase());

                // 注册 / 注销失败：记录到运行态，供前端展示
                if (method != null && method.equals(Request.REGISTER)) {
                    CallIdHeader callIdHeader = (CallIdHeader) response.getHeader(CallIdHeader.NAME);
                    if (callIdHeader != null) {
                        GbPlatformSession session = gbPlatformManager.getSessionByCallId(callIdHeader.getCallId());
                        if (session != null) {
                            session.setRegistered(false);
                            session.setUnregistering(false);
                            session.setLastRegisterError(status + " " + response.getReasonPhrase());
                            sipLogRecorder.platformResponse(session.getPlatform(), method, status,
                                    response.getReasonPhrase(), callIdHeader.getCallId());
                        }
                    }
                }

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
