package com.jorgeolea.contact.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.bucket4j.TimeMeter;
import java.time.Duration;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RateLimiterTest {

    private static final String IP = "203.0.113.7";

    private final AtomicLong now = new AtomicLong();
    private final TimeMeter clock =
            new TimeMeter() {
                @Override
                public long currentTimeNanos() {
                    return now.get();
                }

                @Override
                public boolean isWallClockBased() {
                    return false;
                }
            };
    private final RateLimiter limiter =
            new RateLimiter(new RateLimitProperties(0, 5, 20, 50), clock);

    @Test
    void allowsFiveAttemptsAndSaysHowLongToWait() {
        assertThat(allowedOf(5, IP)).isEqualTo(5);
        assertThat(limiter.tryConsume(IP)).isEqualTo(Duration.ofMinutes(2));

        advance(Duration.ofSeconds(119));
        assertThat(limiter.tryConsume(IP)).isEqualTo(Duration.ofSeconds(1));
        advance(Duration.ofSeconds(1));
        assertThat(limiter.tryConsume(IP)).isZero();
    }

    @Test
    void eachVisitorHasItsOwnLimitButAnIpv6NetworkSharesIt() {
        assertThat(allowedOf(6, IP)).isEqualTo(5);
        assertThat(limiter.tryConsume("203.0.113.8")).isZero();

        assertThat(allowedOf(5, "2001:db8::1")).isEqualTo(5);
        assertThat(limiter.tryConsume("2001:db8::2")).isPositive();
        assertThat(limiter.tryConsume("2001:db8:0:1::1")).isZero();
    }

    @Test
    void theDailyLimitStopsAPatientVisitor() {
        int allowed = 0;
        for (int i = 0; i < 12; i++) {
            allowed += allowedOf(5, IP);
            advance(Duration.ofMinutes(10));
        }
        // 20 at the start, plus the one that comes back every 72 minutes.
        assertThat(allowed).isEqualTo(21);
    }

    @Test
    void theMailLimitIsSharedAndComesBack() {
        for (int i = 0; i < 50; i++) assertThat(limiter.tryConsumeMail()).isTrue();
        assertThat(limiter.tryConsumeMail()).isFalse();

        advance(Duration.ofDays(1));
        assertThat(limiter.tryConsumeMail()).isTrue();
    }

    @Test
    void simultaneousAttemptsDoNotGoOverTheLimit() throws Exception {
        Callable<Boolean> attempt = () -> limiter.tryConsume(IP).isZero();
        int allowed = 0;
        try (var threads = Executors.newFixedThreadPool(16)) {
            for (Future<Boolean> result : threads.invokeAll(Collections.nCopies(500, attempt))) {
                if (result.get()) allowed++;
            }
        }
        assertThat(allowed).isEqualTo(5);
    }

    @ParameterizedTest
    @CsvSource({"-1,5,20,50", "0,0,20,50", "0,5,0,50", "0,5,20,0"})
    void rejectsAnImpossibleConfiguration(int proxies, int tenMinutes, int day, int mails) {
        assertThatThrownBy(() -> new RateLimitProperties(proxies, tenMinutes, day, mails))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private int allowedOf(int attempts, String ip) {
        int allowed = 0;
        for (int i = 0; i < attempts; i++) if (limiter.tryConsume(ip).isZero()) allowed++;
        return allowed;
    }

    private void advance(Duration time) {
        now.addAndGet(time.toNanos());
    }
}
