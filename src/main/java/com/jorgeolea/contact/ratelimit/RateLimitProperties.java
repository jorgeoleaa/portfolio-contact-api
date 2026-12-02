package com.jorgeolea.contact.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

@ConfigurationProperties("contact.rate-limit")
public record RateLimitProperties(
        int trustedProxies, int perTenMinutes, int perDay, int mailsPerDay) {

    public RateLimitProperties {
        Assert.isTrue(trustedProxies >= 0, "TRUSTED_PROXIES cannot be negative");
        Assert.isTrue(
                perTenMinutes > 0 && perDay > 0 && mailsPerDay > 0, "Rate limits must be positive");
    }
}
