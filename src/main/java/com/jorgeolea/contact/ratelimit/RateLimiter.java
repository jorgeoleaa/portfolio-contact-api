package com.jorgeolea.contact.ratelimit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.TimeMeter;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Counters live in memory: they are valid for one instance and start again when it restarts. */
@Component
public class RateLimiter {

    private static final Duration TEN_MINUTES = Duration.ofMinutes(10);
    private static final Duration DAY = Duration.ofDays(1);

    private final RateLimitProperties properties;
    private final TimeMeter clock;
    private final Cache<String, Bucket> visitors;
    private final Bucket mails;

    @Autowired
    public RateLimiter(RateLimitProperties properties) {
        this(properties, TimeMeter.SYSTEM_NANOTIME);
    }

    RateLimiter(RateLimitProperties properties, TimeMeter clock) {
        this.properties = properties;
        this.clock = clock;
        // The maximum size keeps an attack from many addresses from filling the memory.
        this.visitors =
                Caffeine.newBuilder()
                        .maximumSize(50_000)
                        .expireAfterAccess(DAY)
                        .ticker(clock::currentTimeNanos)
                        .build();
        this.mails =
                Bucket.builder()
                        .withCustomTimePrecision(clock)
                        .addLimit(
                                limit ->
                                        limit.capacity(properties.mailsPerDay())
                                                .refillGreedy(properties.mailsPerDay(), DAY))
                        .build();
    }

    /** Counts an attempt. Returns zero if it is allowed, or else how long to wait. */
    public Duration tryConsume(String ip) {
        Bucket bucket = visitors.get(ClientIpResolver.rateLimitKey(ip), key -> newVisitor());
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        return probe.isConsumed() ? Duration.ZERO : Duration.ofNanos(probe.getNanosToWaitForRefill());
    }

    /** Counts an email against the limit shared by all visitors. */
    public boolean tryConsumeMail() {
        return mails.tryConsume(1);
    }

    private Bucket newVisitor() {
        return Bucket.builder()
                .withCustomTimePrecision(clock)
                .addLimit(
                        limit ->
                                limit.capacity(properties.perTenMinutes())
                                        .refillGreedy(properties.perTenMinutes(), TEN_MINUTES))
                .addLimit(
                        limit ->
                                limit.capacity(properties.perDay())
                                        .refillGreedy(properties.perDay(), DAY))
                .build();
    }
}
