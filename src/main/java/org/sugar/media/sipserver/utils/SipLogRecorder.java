package org.sugar.media.sipserver.utils;

import cn.hutool.core.util.StrUtil;
import gov.nist.javax.sip.RequestEventExt;
import gov.nist.javax.sip.message.SIPRequest;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.model.gb.GbSipLogModel;
import org.sugar.media.service.gb.GbSipLogService;

import javax.sip.header.CallIdHeader;
import javax.sip.header.ExpiresHeader;
import javax.sip.header.ToHeader;
import javax.sip.message.Message;
import javax.sip.message.Request;
import javax.sip.message.Response;

/**
 * sipserver 各处理器的统一日志埋点入口。
 *
 * 所有写入都做异常兜底，保证日志故障不影响 SIP 报文处理。
 */
@Slf4j
@Component
public class SipLogRecorder {

    @Resource
    private GbSipLogService gbSipLogService;

    @Resource
    private SipUtils sipUtils;

    /** 收到对端发来的 SIP 请求 */
    public void incomingRequest(RequestEventExt evtExt) {
        try {
            SIPRequest request = (SIPRequest) evtExt.getRequest();
            String deviceId = safeFromUserId(request);
            if (StrUtil.isBlank(deviceId)) {
                return;
            }
            String method = request.getMethod();
            GbSipLogModel entry = base(deviceId, "IN", method, describeRequest(request), "INFO");
            entry.setCallId(callId(request));
            entry.setRemoteHost(evtExt.getRemoteIpAddress());
            entry.setRemotePort(sipUtils.getPort(evtExt));
            entry.setDetail(request.toString());
            gbSipLogService.record(entry);
        } catch (Exception e) {
            log.debug("记录收到的 SIP 请求日志失败: {}", e.getMessage());
        }
    }

    /** 本平台发出的 SIP 请求 */
    public void outgoingRequest(Request request, String deviceId, String event) {
        try {
            if (request == null) {
                return;
            }
            if (StrUtil.isBlank(deviceId)) {
                deviceId = peerIdFromTo(request);
            }
            if (StrUtil.isBlank(deviceId)) {
                return;
            }
            GbSipLogModel entry = base(deviceId, "OUT", request.getMethod(), event, "INFO");
            entry.setCallId(callId(request));
            entry.setDetail(request.toString());
            gbSipLogService.record(entry);
        } catch (Exception e) {
            log.debug("记录发出的 SIP 请求日志失败: {}", e.getMessage());
        }
    }

    /** 收到对端的 SIP 响应 */
    public void incomingResponse(Response response, String method, String event) {
        try {
            String deviceId = peerIdFromTo(response);
            if (StrUtil.isBlank(deviceId)) {
                return;
            }
            int status = response.getStatusCode();
            GbSipLogModel entry = base(deviceId, "IN",
                    StrUtil.isBlank(method) ? "RESPONSE" : method,
                    StrUtil.isBlank(event) ? "收到响应 " + status : event,
                    status < 400 ? "SUCCESS" : "FAIL");
            entry.setStatusCode(status);
            entry.setCallId(callId(response));
            entry.setDetail(response.toString());
            gbSipLogService.record(entry);
        } catch (Exception e) {
            log.debug("记录收到的 SIP 响应日志失败: {}", e.getMessage());
        }
    }

    /** 本平台发出的 SIP 响应 */
    public void outgoingResponse(Message request, int status, String event) {
        try {
            String deviceId = safeFromUserId(request);
            if (StrUtil.isBlank(deviceId)) {
                return;
            }
            String method = request instanceof Request req ? req.getMethod() : "RESPONSE";
            GbSipLogModel entry = base(deviceId, "OUT", "RESPONSE",
                    StrUtil.isBlank(event) ? "响应 " + status : event,
                    status < 400 ? "SUCCESS" : "FAIL");
            entry.setStatusCode(status);
            entry.setCallId(callId(request));
            entry.setDetail("method=" + method + ", status=" + status
                    + (StrUtil.isBlank(event) ? "" : ", event=" + event));
            gbSipLogService.record(entry);
        } catch (Exception e) {
            log.debug("记录发出的 SIP 响应日志失败: {}", e.getMessage());
        }
    }

    /**
     * 记录一条级联平台日志（sipclient 注册/注销/心跳/目录推送等调用）。
     */
    public void platform(GbPlatformModel platform, String direction, String messageType,
                         String event, String statusCode, String result,
                         String detail, String callId) {
        try {
            if (platform == null) {
                return;
            }
            GbSipLogModel entry = new GbSipLogModel();
            entry.setPlatformId(platform.getId());
            entry.setPlatformName(platform.getName());
            entry.setDeviceId(platform.getPlatformId());
            entry.setDirection(direction);
            entry.setMessageType(messageType);
            entry.setEvent(event);
            if (StrUtil.isNotBlank(statusCode)) {
                try {
                    entry.setStatusCode(Integer.valueOf(statusCode));
                } catch (NumberFormatException ignored) {
                    // 非数字状态码忽略
                }
            }
            entry.setResult(result);
            entry.setDetail(detail);
            entry.setCallId(callId);
            entry.setRemoteHost(platform.getServerIp());
            entry.setRemotePort(platform.getServerPort());
            gbSipLogService.recordPlatform(entry);
        } catch (Exception e) {
            log.debug("记录级联平台 SIP 日志失败: {}", e.getMessage());
        }
    }

    /** 级联平台侧收到响应（按 session 的平台维度记录） */
    public void platformResponse(GbPlatformModel platform, String method, int status,
                                 String reason, String callId) {
        if (platform == null) {
            return;
        }
        String event = (StrUtil.isBlank(method) ? "" : method + " ")
                + "响应 " + status + (StrUtil.isBlank(reason) ? "" : " " + reason);
        platform(platform, "IN", StrUtil.isBlank(method) ? "RESPONSE" : method,
                event, String.valueOf(status), status < 400 ? "SUCCESS" : "FAIL",
                "method=" + method + ", status=" + status + ", reason=" + reason, callId);
    }

    private GbSipLogModel base(String deviceId, String direction, String messageType,
                               String event, String result) {
        GbSipLogModel entry = new GbSipLogModel();
        entry.setDeviceId(deviceId);
        entry.setDirection(direction);
        entry.setMessageType(StrUtil.isBlank(messageType) ? "UNKNOWN" : messageType.toUpperCase());
        entry.setEvent(event);
        entry.setResult(result);
        return entry;
    }

    /** 请求里的 From.user 就是对端设备国标编号 */
    private String safeFromUserId(Message message) {
        try {
            return sipUtils.getDeviceId((SIPRequest) message);
        } catch (Exception e) {
            return null;
        }
    }

    /** 响应里的 To.user 是对端编号（REGISTER 响应为上级平台编号） */
    private String peerIdFromTo(Message message) {
        try {
            ToHeader to = (ToHeader) message.getHeader(ToHeader.NAME);
            if (to == null || to.getAddress() == null || to.getAddress().getURI() == null) {
                return null;
            }
            if (to.getAddress().getURI() instanceof javax.sip.address.SipURI uri) {
                return uri.getUser();
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private String callId(Message message) {
        try {
            CallIdHeader header = (CallIdHeader) message.getHeader(CallIdHeader.NAME);
            return header == null ? null : header.getCallId();
        } catch (Exception e) {
            return null;
        }
    }

    /** 根据 SIP 方法与 MANSCDP 命令给出可读摘要 */
    private String describeRequest(SIPRequest request) {
        String method = request.getMethod();
        try {
            if (Request.REGISTER.equals(method)) {
                ExpiresHeader expires = (ExpiresHeader) request.getHeader(ExpiresHeader.NAME);
                return expires != null && expires.getExpires() == 0 ? "设备注销" : "设备注册";
            }
            if (Request.MESSAGE.equals(method)) {
                byte[] raw = request.getRawContent();
                String xml = raw == null ? null : sipUtils.getXmlContent(raw);
                if (StrUtil.isNotBlank(xml)) {
                    String cmd = sipUtils.getCmdType(xml);
                    if (StrUtil.isBlank(cmd)) {
                        cmd = sipUtils.getClientCmdType(xml);
                    }
                    if (StrUtil.isNotBlank(cmd)) {
                        return switch (cmd) {
                            case "Heartbeat" -> "心跳上报";
                            case "Catalog" -> "目录查询/上报";
                            case "DeviceInfo" -> "设备信息查询/上报";
                            case "Alarm" -> "报警通知";
                            case "Notify" -> "事件通知";
                            default -> cmd + " 消息";
                        };
                    }
                }
                return "MESSAGE 消息";
            }
            if (Request.INVITE.equals(method)) {
                return "点播邀请";
            }
            if (Request.BYE.equals(method)) {
                return "结束点播";
            }
            if (Request.ACK.equals(method)) {
                return "点播确认";
            }
        } catch (Exception e) {
            log.debug("解析 SIP 日志摘要失败: {}", e.getMessage());
        }
        return method + " 请求";
    }
}
