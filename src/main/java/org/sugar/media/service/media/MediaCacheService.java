package org.sugar.media.service.media;

import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.*;
import org.springframework.stereotype.Service;
import org.sugar.media.enums.StatusEnum;
import org.sugar.media.utils.LeastConnectionUtil;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Date:2024/11/16 11:54:17
 * Author：Tobin
 * Description: 缓存流媒体服务器 在线状态
 */
@Service
public class MediaCacheService {

    public static String REDIS_KEY_PREFIX = "media_status:"; // Key 的前缀

    /** ZLM 未上报 aliveInterval 时兜底的心跳间隔（毫秒） */
    private static final long DEFAULT_HEARTBEAT_MS = 10 * 1000;
    /** 状态 key 的最小存活时间，避免心跳间隔配置过小导致频繁过期 */
    private static final long MIN_STATUS_TTL_MS = 20 * 1000;
    /** TTL 缓冲：在心跳间隔基础上额外叠加，容忍网络抖动 / GC 停顿 / Redis 慢查询 */
    private static final long TTL_BUFFER_MS = 5 * 1000;

    @Resource
    private StringRedisTemplate stringRedisTemplate;


    /**
     * 保存媒体状态并设置 TTL。
     * TTL 取「2 倍心跳间隔 + 缓冲」，且不低于最小存活时间。
     * 旧实现仅「心跳间隔 + 5 秒」，心跳稍有延迟 key 就会过期，
     * 触发 offline 后下一个心跳又 online，造成状态反复横跳。
     */
    public void setMediaStatus(Long mediaId, String status, Float seconds) {

        String key = REDIS_KEY_PREFIX + mediaId;

        long heartbeatMs = (seconds != null && seconds > 0)
                ? Convert.toLong(seconds * 1000)
                : DEFAULT_HEARTBEAT_MS;
        long expTime = Math.max(heartbeatMs * 2 + TTL_BUFFER_MS, MIN_STATUS_TTL_MS);

        if (status.equals(StatusEnum.online.getStatus())) {
            LeastConnectionUtil.addServerList(Convert.toStr(mediaId));
        }
        stringRedisTemplate.opsForValue().set(key, status, expTime, TimeUnit.MILLISECONDS);
    }

    // 获取媒体状态
    public String getMediaStatus(Long mediaId) {
        String key = REDIS_KEY_PREFIX + mediaId;
        return stringRedisTemplate.opsForValue().get(key);
    }

    // 删除媒体状态
    public void removeMediaStatus(Long mediaId) {
        String key = REDIS_KEY_PREFIX + mediaId;
        stringRedisTemplate.delete(key);
    }

    // 判断媒体是否在线
    public boolean isOnline(Long mediaId) {

        String status = this.getMediaStatus(mediaId);


        if (StrUtil.isBlank(status)) return false;


        return status.equals(StatusEnum.online.getStatus());
    }

    public List<Long> getOnlineList() {
        // 创建 scan 配置，匹配所有以 media_status: 开头的键
        ScanOptions options = ScanOptions.scanOptions().match(REDIS_KEY_PREFIX + "*").build();

        // 使用 try-with-resources 语法自动关闭游标
        List<Long> ids = new ArrayList<>();
        try (Cursor<String> scan = stringRedisTemplate.scan(options)) {
            // 获取键的值

            // key -> keys.add(key)
            scan.forEachRemaining(key -> {

                // scan 到 key 后、get 之前 key 可能刚好过期，此时 get 返回 null，
                // 必须用常量字符串做 equals，避免 NPE
                String online = stringRedisTemplate.opsForValue().get(key);
                if (StatusEnum.online.getStatus().equals(online)) {
                    ids.add(Convert.toLong(key.replace(REDIS_KEY_PREFIX, "")));
                }
            });
        }
        return ids;

    }
}
