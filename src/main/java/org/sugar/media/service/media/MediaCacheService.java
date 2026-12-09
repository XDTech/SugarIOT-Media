package org.sugar.media.service.media;

import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.sugar.media.enums.StatusEnum;
import org.sugar.media.utils.LeastConnectionUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Date:2024/11/16 11:54:17
 * Author：Tobin
 * Description: 缓存流媒体服务器 在线状态
 *
 * 【在线判定机制 - 重构】
 * 旧实现：key 的值固定 "1"，靠 key 是否存在（TTL 是否过期）判定在线。
 *   云环境开启 Redis 过期通知后，ZLM 跨容器心跳偶有抖动，key 在两次心跳之间
 *   过期 → 推 expired 事件 → 广播 offline → 下一跳心跳又写回 online，反复横跳。
 * 新实现：key 的值存「最后心跳时间戳:判定阈值」，key 设很长的兜底 TTL（只做僵尸
 *   数据清理，不参与在线判定）。在线与否由「时间戳是否新鲜」决定，与 key 的过期
 *   事件彻底解耦。心跳抖动 / Redis 通知配置 / 实例数量都不再造成状态反复。
 */
@Service
public class MediaCacheService {

    public static String REDIS_KEY_PREFIX = "media_status:"; // Key 的前缀

    /** 心跳间隔缺失时的兜底值（毫秒） */
    private static final long DEFAULT_HEARTBEAT_MS = 10 * 1000;
    /** 在线判定阈值系数：容忍 3 个心跳周期的心跳丢失/延迟 */
    private static final long HEARTBEAT_TOLERANCE = 3;
    /** 在线判定阈值下限：至少容忍 30 秒 */
    private static final long MIN_ONLINE_THRESHOLD_MS = 30 * 1000;
    /** key 兜底 TTL：仅清理僵尸数据，不参与在线判定（远大于判定阈值） */
    private static final long KEY_TTL_MS = 7L * 24 * 60 * 60 * 1000;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 心跳上报 / 状态写入。
     *
     * @param mediaId 媒体服务器 id
     * @param status  状态值，见 {@link StatusEnum}
     * @param seconds 心跳间隔（秒），对应 ZLM 的 hook.alive_interval，可为 null
     */
    public void setMediaStatus(Long mediaId, String status, Float seconds) {
        String key = REDIS_KEY_PREFIX + mediaId;

        if (StatusEnum.online.getStatus().equals(status)) {
            long heartbeatMs = (seconds != null && seconds > 0)
                    ? Convert.toLong(seconds * 1000)
                    : DEFAULT_HEARTBEAT_MS;
            long thresholdMs = Math.max(heartbeatMs * HEARTBEAT_TOLERANCE, MIN_ONLINE_THRESHOLD_MS);

            // value = 最后心跳时间戳:判定阈值；长 TTL 兜底清理，不参与在线判定
            String value = System.currentTimeMillis() + ":" + thresholdMs;
            stringRedisTemplate.opsForValue().set(key, value, KEY_TTL_MS, TimeUnit.MILLISECONDS);
            LeastConnectionUtil.addServerList(Convert.toStr(mediaId));
        } else {
            // 明确的离线：删除标记并从负载列表移除
            stringRedisTemplate.delete(key);
            LeastConnectionUtil.removeServerList(Convert.toStr(mediaId));
        }
    }

    // 获取媒体状态原始值
    public String getMediaStatus(Long mediaId) {
        return stringRedisTemplate.opsForValue().get(REDIS_KEY_PREFIX + mediaId);
    }

    // 删除媒体状态
    public void removeMediaStatus(Long mediaId) {
        stringRedisTemplate.delete(REDIS_KEY_PREFIX + mediaId);
        LeastConnectionUtil.removeServerList(Convert.toStr(mediaId));
    }

    // 判断媒体是否在线：以最后心跳时间戳是否新鲜为准
    public boolean isOnline(Long mediaId) {
        boolean online = isOnlineValue(this.getMediaStatus(mediaId));
        if (!online) {
            LeastConnectionUtil.removeServerList(Convert.toStr(mediaId));
        }
        return online;
    }

    /**
     * 解析 value 判定在线，供 isOnline / getOnlineList 复用。
     * 新格式为「时间戳:阈值」；旧数据为纯 "1"/"0"，做兼容避免部署瞬间集体离线。
     */
    private boolean isOnlineValue(String value) {
        if (StrUtil.isBlank(value)) return false;
        try {
            int idx = value.indexOf(':');
            if (idx < 0) {
                // 兼容部署瞬间的旧数据格式
                return StatusEnum.online.getStatus().equals(value);
            }
            long lastHeartbeat = Convert.toLong(value.substring(0, idx));
            long threshold = Convert.toLong(value.substring(idx + 1));
            return System.currentTimeMillis() - lastHeartbeat <= threshold;
        } catch (Exception e) {
            return false;
        }
    }

    public List<Long> getOnlineList() {
        ScanOptions options = ScanOptions.scanOptions().match(REDIS_KEY_PREFIX + "*").build();

        List<Long> ids = new ArrayList<>();
        try (Cursor<String> scan = stringRedisTemplate.scan(options)) {
            scan.forEachRemaining(key -> {
                String value = stringRedisTemplate.opsForValue().get(key);
                if (isOnlineValue(value)) {
                    ids.add(Convert.toLong(key.replace(REDIS_KEY_PREFIX, "")));
                }
            });
        }
        return ids;
    }
}
