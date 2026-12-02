package com.jorgeolea.contact.turnstile;

import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

/** The application does not start with an unsafe configuration. */
@ConfigurationProperties("contact.turnstile")
public record TurnstileProperties(
        String baseUrl, String secret, Set<String> hostnames, String action, boolean allowTestSecret) {

    public TurnstileProperties {
        Assert.hasText(secret, "TURNSTILE_SECRET_KEY is missing");
        Assert.notEmpty(hostnames, "TURNSTILE_HOSTNAMES is missing");
        Assert.hasText(action, "contact.turnstile.action is missing");
        Assert.isTrue(
                allowTestSecret || !isTestSecret(secret),
                "TURNSTILE_SECRET_KEY is a test key, which accepts everybody");
    }

    /** Test keys answer with a fixed hostname and token, and without action. */
    boolean usesTestSecret() {
        return isTestSecret(secret);
    }

    private static boolean isTestSecret(String secret) {
        return secret.matches("[123]x0{20,}AA");
    }

    @Override
    public String toString() {
        return "TurnstileProperties[hidden]";
    }
}
