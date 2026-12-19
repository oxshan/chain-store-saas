package com.chainstore.auth.service.impl;

import com.chainstore.auth.api.AuthErrorCode;
import com.chainstore.auth.config.SmsCodeProperties;
import com.chainstore.auth.enums.SmsScene;
import com.chainstore.auth.service.VerificationCodeService;
import com.chainstore.common.error.BizException;
import com.chainstore.common.sms.SmsSendException;
import com.chainstore.common.sms.SmsService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/**
 * 短信验证码：生成、频控、校验。全部状态在 Redis，不建表。
 *
 * <ul>
 *   <li>6 位数字，有效期 5 分钟；Redis 里只存 SHA-256 哈希，不存明文；</li>
 *   <li>频控：同一手机号 60 秒 1 次、每天 10 次；同一 IP 每小时 50 次。三项在一个 Lua 脚本里原子地检查并计数，
 *       并发请求不会多发，被拒绝的请求不占用次数；</li>
 *   <li>校验：比对成功后立即删除（一个验证码只能用一次）；输错达到上限后作废，需要重新获取。</li>
 * </ul>
 * 时间（发送间隔、过期）按注入的 {@link Clock} 计算并写在 Redis 的值里，Redis 自身的 TTL 只负责清理。
 */
@Service
@EnableConfigurationProperties(SmsCodeProperties.class)
public class VerificationCodeServiceImpl implements VerificationCodeService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("yyyyMMddHH");

    /**
     * KEYS: 1 发送间隔 2 手机号当日计数 3 IP 当前小时计数；
     * ARGV: 1 当前毫秒 2 间隔毫秒 3 每日上限 4 IP 每小时上限 5 当日计数 TTL 秒 6 小时计数 TTL 秒。
     * 返回 {结果, 还需等待的毫秒}：0 通过并已计数；1 间隔未到；2 超过每日上限；3 超过 IP 上限。
     */
    private static final RedisScript<List> ACQUIRE = new DefaultRedisScript<>("""
            local now = tonumber(ARGV[1])
            local cooldown = tonumber(ARGV[2])
            local last = tonumber(redis.call('GET', KEYS[1]))
            if last and now - last < cooldown then
              local wait = last + cooldown - now
              if wait > cooldown then wait = cooldown end
              return {1, wait}
            end
            if tonumber(redis.call('GET', KEYS[2]) or '0') >= tonumber(ARGV[3]) then return {2, 0} end
            if tonumber(redis.call('GET', KEYS[3]) or '0') >= tonumber(ARGV[4]) then return {3, 0} end
            redis.call('SET', KEYS[1], ARGV[1], 'PX', cooldown)
            redis.call('INCR', KEYS[2])
            redis.call('EXPIRE', KEYS[2], tonumber(ARGV[5]))
            redis.call('INCR', KEYS[3])
            redis.call('EXPIRE', KEYS[3], tonumber(ARGV[6]))
            return {0, 0}
            """, List.class);

    /**
     * KEYS: 1 验证码；ARGV: 1 待校验的哈希 2 当前毫秒 3 最多输错次数。
     * 返回 1 通过（并删除验证码）；0 不通过（不存在、过期、不匹配都一样）。
     */
    private static final RedisScript<Long> VERIFY = new DefaultRedisScript<>("""
            local hash = redis.call('HGET', KEYS[1], 'hash')
            if not hash then return 0 end
            if tonumber(ARGV[2]) >= tonumber(redis.call('HGET', KEYS[1], 'expireAt')) then
              redis.call('DEL', KEYS[1])
              return 0
            end
            if hash == ARGV[1] then
              redis.call('DEL', KEYS[1])
              return 1
            end
            if redis.call('HINCRBY', KEYS[1], 'fails', 1) >= tonumber(ARGV[3]) then
              redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final SmsService sms;
    private final SmsCodeProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public VerificationCodeServiceImpl(StringRedisTemplate redis, SmsService sms, SmsCodeProperties properties, Clock clock) {
        this.redis = redis;
        this.sms = sms;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 发送验证码。
     *
     * @return 多少秒后可以再次发送
     * @throws BizException 超频（{@code 122001}–{@code 122003}）或短信通道失败（{@code 129001}）
     */
    @Override
    public int send(SmsScene scene, String phone, String clientIp) {
        LocalDateTime now = LocalDateTime.now(clock);
        long nowMillis = clock.millis();
        String cooldownKey = "sms:cooldown:" + scene + ":" + phone;
        String dayKey = "sms:day:" + phone + ":" + now.format(DAY);
        String ipKey = "sms:ip:" + (clientIp == null || clientIp.isBlank() ? "unknown" : clientIp) + ":" + now.format(HOUR);

        List<?> result = redis.execute(ACQUIRE, List.of(cooldownKey, dayKey, ipKey),
                Long.toString(nowMillis),
                Long.toString(properties.cooldown().toMillis()),
                Integer.toString(properties.dailyLimit()),
                Integer.toString(properties.ipHourlyLimit()),
                Long.toString(Duration.ofHours(25).toSeconds()),
                Long.toString(Duration.ofMinutes(61).toSeconds()));
        int outcome = ((Number) result.get(0)).intValue();
        switch (outcome) {
            case 0 -> {
            }
            case 1 -> {
                long seconds = Math.max(1, (((Number) result.get(1)).longValue() + 999) / 1000);
                throw BizException.withData(AuthErrorCode.SMS_CODE_TOO_FREQUENT, Map.of("retryAfterSeconds", (int) seconds), seconds);
            }
            case 2 -> throw new BizException(AuthErrorCode.SMS_CODE_DAILY_LIMIT);
            default -> throw new BizException(AuthErrorCode.SMS_CODE_IP_LIMIT);
        }

        String code = String.format("%06d", random.nextInt(1_000_000));
        String codeKey = codeKey(scene, phone);
        // 新验证码覆盖旧的（旧验证码随即失效，输错次数清零）
        redis.delete(codeKey);
        redis.opsForHash().putAll(codeKey, Map.of(
                "hash", hash(scene, phone, code),
                "expireAt", Long.toString(nowMillis + properties.ttl().toMillis())));
        redis.expire(codeKey, properties.ttl().plusSeconds(60));
        try {
            sms.send(phone, scene.name(), scene.template(),
                    Map.of("code", code, "minutes", Long.toString(properties.ttl().toMinutes())));
        } catch (SmsSendException e) {
            // 没发出去：验证码作废，并放开发送间隔让用户可以马上重试（当日次数仍然计入，防止借失败刷通道）
            redis.delete(List.of(codeKey, cooldownKey));
            throw BizException.withCause(AuthErrorCode.SMS_SEND_FAILED, e);
        }
        return (int) properties.cooldown().toSeconds();
    }

    /** 校验验证码；通过后验证码即作废。不存在、已过期、不匹配都返回 false。 */
    @Override
    public boolean verify(SmsScene scene, String phone, String code) {
        if (code == null || !code.matches("\\d{6}")) {
            return false;
        }
        Long ok = redis.execute(VERIFY, List.of(codeKey(scene, phone)),
                hash(scene, phone, code), Long.toString(clock.millis()), Integer.toString(properties.maxAttempts()));
        return ok != null && ok == 1L;
    }

    static String codeKey(SmsScene scene, String phone) {
        return "sms:code:" + scene + ":" + phone;
    }

    /** 哈希里带上场景和手机号：同一个验证码在不同手机号下的哈希不同。 */
    static String hash(SmsScene scene, String phone, String code) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((scene + ":" + phone + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
