package org.sugar.media.beans.gb;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * Date:2026/09/12 18:42:53
 * Author：Tobin
 * Description:
 */
@Data
public class SdpInfo {

    /**
     * RTP 接收 IP
     */
    private String ip;

    /**
     * RTP 接收端口
     */
    private int port;

    /**
     * SSRC
     */
    private String ssrc;

    /**
     * 媒体类型
     */
    private String media;

    /**
     * RTP payload types
     */
    private List<Integer> payloadTypes = new ArrayList<>();

    /**
     * 是否 recvonly
     */
    private boolean recvOnly;

    /**
     * 是否 sendonly
     */
    private boolean sendOnly;

    /**
     * u= 后面的设备/通道信息
     */
    private String sessionUri;

    /**
     * o= 后面的用户名
     */
    private String originUsername;
}