package com.enterprise.rag.tenant;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

/**
 * 问答防刷限流(防脚本批量调用烧 Token):
 * - 每访客每分钟最多 15 次问答;
 * - 每访客每天最多 300 次问答;
 * 内存计数,单机部署足够;配合 nginx 按 IP 限流(limit_req)与百炼控制台余额告警构成三层防护。
 */
@Service
public class RateLimitService {

    private static final int MINUTE_LIMIT = 15;
    private static final int DAY_LIMIT = 300;
    private static final long WINDOW_MS = 60_000L;

    /** tenantId -> 分钟窗口内的时间戳队列 */
    private final ConcurrentHashMap<String, Deque<Long>> minuteHits = new ConcurrentHashMap<>();
    /** tenantId -> [epochDay, 当天计数] */
    private final ConcurrentHashMap<String, long[]> dayCount = new ConcurrentHashMap<>();

    /** 尝试放行一次问答;超限返回 false。 */
    public boolean allow(String tenantId) {
        long now = System.currentTimeMillis();

        // 防内存无限增长:超过 2 万个租户时整体清空(单机演示规模不可能达到)
        if (minuteHits.size() > 20_000) {
            minuteHits.clear();
            dayCount.clear();
        }

        Deque<Long> dq = minuteHits.computeIfAbsent(tenantId, k -> new ArrayDeque<>());
        synchronized (dq) {
            while (!dq.isEmpty() && dq.peekFirst() < now - WINDOW_MS) {
                dq.pollFirst();
            }
            if (dq.size() >= MINUTE_LIMIT) {
                return false;
            }
            dq.addLast(now);
        }

        long[] arr = dayCount.computeIfAbsent(tenantId, k -> new long[]{0, 0});
        synchronized (arr) {
            long today = LocalDate.now().toEpochDay();
            if (arr[0] != today) {
                arr[0] = today;
                arr[1] = 0;
            }
            if (arr[1] >= DAY_LIMIT) {
                return false;
            }
            arr[1]++;
        }
        return true;
    }

    /** 限流专用异常,由全局处理器转 429。 */
    public static class RateLimitedException extends RuntimeException {
        public RateLimitedException(String message) {
            super(message);
        }
    }
}
