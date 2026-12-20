package com.experio.ai.quota;

import com.experio.ai.search.AiUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Daily allowance of an AI feature per user, e.g. 20 chat answers per UTC day. Every answer costs real
 * money at Gemini; without a quota one user (or one stolen token) could run up the bill.
 * <p>
 * <b>Why Redis:</b> one counter per user and day ({@code ai:quota:chat:<user>:2026-12-19}) that deletes
 * itself (TTL), shared by every instance of this service, and updated atomically.
 * <p>
 * <b>Why a Lua script:</b> "increment, and undo if over the limit" must be one step. As two separate
 * commands, two parallel requests could both read 19, both pass, and make it 21. Redis runs a script
 * without interleaving any other command.
 * <p>
 * <b>Reserve, then refund on failure:</b> the use is taken <i>before</i> calling Gemini (so parallel
 * requests cannot overshoot) and given back if the answer failed without producing anything.
 * <p>
 * <b>Fail closed:</b> if Redis is unreachable, the quota cannot be checked, so the request is refused
 * (503). The gateway's rate limiter fails open because it only smooths traffic; this quota protects
 * the bill, and "unlimited Gemini while Redis is down" is the worse failure.
 */
@Service
public class AiQuota {

    private static final Logger log = LoggerFactory.getLogger(AiQuota.class);

    /** Longer than a day, so a counter outlives its day even with clock skew between instances. */
    private static final Duration KEY_TTL = Duration.ofHours(48);

    /** Returns the new count, or -1 (and changes nothing) when the limit is already reached. */
    private static final RedisScript<Long> RESERVE = RedisScript.of("""
            local used = redis.call('INCR', KEYS[1])
            if used == 1 then
              redis.call('EXPIRE', KEYS[1], ARGV[2])
            end
            if used > tonumber(ARGV[1]) then
              redis.call('DECR', KEYS[1])
              return -1
            end
            return used
            """, Long.class);

    /** Gives one use back, never going below zero. */
    private static final RedisScript<Long> RELEASE = RedisScript.of("""
            local used = tonumber(redis.call('GET', KEYS[1]) or '0')
            if used > 0 then
              return redis.call('DECR', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final QuotaProperties properties;
    private final Clock clock;

    AiQuota(StringRedisTemplate redis, QuotaProperties properties, Clock clock) {
        this.redis = redis;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Takes one use of today's quota.
     *
     * @throws QuotaExceededException when today's quota is used up
     * @throws AiUnavailableException when Redis cannot be reached
     */
    public QuotaReservation reserve(UUID userId, AiFeature feature) {
        LocalDate today = LocalDate.now(clock);
        String key = key(feature, userId, today);
        int limit = properties.dailyLimit(feature);
        Long used;
        try {
            used = redis.execute(RESERVE, List.of(key), String.valueOf(limit), String.valueOf(KEY_TTL.toSeconds()));
        } catch (DataAccessException e) {
            throw new AiUnavailableException("The quota store (Redis) is not available", e);
        }
        if (used == null || used < 0) {
            throw new QuotaExceededException(feature, limit, resetsAt(today));
        }
        return new QuotaReservation(key, (int) (limit - used));
    }

    /** Refund for a use that produced nothing. Best effort: failing to refund must not fail the request. */
    public void release(QuotaReservation reservation) {
        try {
            redis.execute(RELEASE, List.of(reservation.key()));
        } catch (DataAccessException e) {
            log.warn("Could not refund quota {}: {}", reservation.key(), e.getMessage());
        }
    }

    public QuotaStatus status(UUID userId, AiFeature feature) {
        LocalDate today = LocalDate.now(clock);
        int limit = properties.dailyLimit(feature);
        String value;
        try {
            value = redis.opsForValue().get(key(feature, userId, today));
        } catch (DataAccessException e) {
            throw new AiUnavailableException("The quota store (Redis) is not available", e);
        }
        int used = value == null ? 0 : Math.min(Integer.parseInt(value), limit);
        return new QuotaStatus(limit, used, limit - used, resetsAt(today));
    }

    private static String key(AiFeature feature, UUID userId, LocalDate day) {
        return "ai:quota:" + feature.key() + ":" + userId + ":" + day;
    }

    private static Instant resetsAt(LocalDate today) {
        return today.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
    }
}
