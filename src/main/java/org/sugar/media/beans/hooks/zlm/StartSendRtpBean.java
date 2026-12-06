package org.sugar.media.beans.hooks.zlm;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * Date:2026/12/06 19:27:04
 * Author：Tobin
 * Description:
 */

@Data
public class StartSendRtpBean {
    /**
     * 返回状态码，0成功
     */
    private Integer code;

    /**
     * 错误信息
     */
    private String msg;

    /**
     * ZLM本地RTP发送端口
     */
    @JsonProperty("local_port")
    private Integer localPort;
}
