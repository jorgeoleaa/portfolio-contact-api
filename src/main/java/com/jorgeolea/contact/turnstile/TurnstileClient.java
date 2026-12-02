package com.jorgeolea.contact.turnstile;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.jorgeolea.contact.error.UnavailableException;
import com.jorgeolea.contact.error.VerificationException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class TurnstileClient {

    private static final int TOKEN_MAX = 2048;

    /** These errors are ours or Cloudflare's, not the visitor's. */
    private static final Set<String> SERVER_ERRORS =
            Set.of("missing-input-secret", "invalid-input-secret", "bad-request", "internal-error");

    private final RestClient client;
    private final TurnstileProperties properties;

    /**
     * Cloudflare can accept a token twice if both requests arrive almost together. Tokens expire
     * after 5 minutes and only valid ones are stored, so this stays small.
     */
    private final Cache<String, Boolean> usedTokens =
            Caffeine.newBuilder().maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(6)).build();

    public TurnstileClient(RestClient.Builder builder, TurnstileProperties properties) {
        this.client = builder.baseUrl(properties.baseUrl()).build();
        this.properties = properties;
    }

    /** Returns only if the token is valid. If Cloudflare does not answer, nobody passes. */
    public void verify(String token, String clientIp) {
        if (token.isEmpty() || token.length() > TOKEN_MAX) {
            throw new VerificationException("missing or oversized token");
        }

        Result result = request(token, clientIp);
        if (!result.success()) {
            List<String> errors = result.errors() == null ? List.of() : result.errors();
            if (errors.stream().anyMatch(SERVER_ERRORS::contains)) {
                throw new UnavailableException("Turnstile answered " + errors);
            }
            throw new VerificationException(errors.toString());
        }

        if (properties.usesTestSecret()) return;

        if (!properties.action().equals(result.action())) {
            throw new VerificationException("unexpected action");
        }
        if (result.hostname() == null || !properties.hostnames().contains(result.hostname())) {
            throw new VerificationException("unexpected hostname");
        }
        if (usedTokens.asMap().putIfAbsent(token, true) != null) {
            throw new VerificationException("token already used");
        }
    }

    private Result request(String token, String clientIp) {
        Result result;
        try {
            result =
                    client.post()
                            .uri("/turnstile/v0/siteverify")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(
                                    Map.of(
                                            "secret", properties.secret(),
                                            "response", token,
                                            "remoteip", clientIp))
                            .retrieve()
                            // The error codes of the body say whose fault it is.
                            .onStatus(HttpStatusCode::is4xxClientError, (request, response) -> {})
                            .body(Result.class);
        } catch (RestClientException exception) {
            throw new UnavailableException("Turnstile did not answer correctly", exception);
        }
        if (result == null) throw new UnavailableException("Turnstile answered without body");
        return result;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Result(
            boolean success,
            String hostname,
            String action,
            @JsonProperty("error-codes") List<String> errors) {}
}
