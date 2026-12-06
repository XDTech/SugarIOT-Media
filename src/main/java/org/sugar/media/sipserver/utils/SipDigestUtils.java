package org.sugar.media.sipserver.utils;

import cn.hutool.crypto.digest.DigestUtil;

/**
 * Date:2026/09/11 09:55:11
 * Author：Tobin
 * Description:
 */
public class SipDigestUtils {
    /**
     * 计算 SIP Digest Authorization 的 response
     *
     * @param username 用户名，一般是设备ID
     * @param realm    401 返回的 realm
     * @param password 上级平台配置的密码
     * @param method   SIP 方法，例如 REGISTER
     * @param uri      Request-URI
     * @param nonce    401 返回的 nonce
     */
    public static String createResponse(
            String username,
            String realm,
            String password,
            String method,
            String uri,
            String nonce) {

        // HA1
        String ha1 = DigestUtil.md5Hex(
                username + ":" + realm + ":" + password
        );

        // HA2
        String ha2 = DigestUtil.md5Hex(
                method + ":" + uri
        );

        // response
        return DigestUtil.md5Hex(
                ha1 + ":" + nonce + ":" + ha2
        );
    }
}
