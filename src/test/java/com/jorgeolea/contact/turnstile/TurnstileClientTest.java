package com.jorgeolea.contact.turnstile;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.jorgeolea.contact.error.UnavailableException;
import com.jorgeolea.contact.error.VerificationException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

class TurnstileClientTest {

    private static final String URL = "/turnstile/v0/siteverify";
    private static final String TEST_SECRET = "1x0000000000000000000000000000000AA";
    private static final String VALID =
            """
            {"success":true,"hostname":"example.pages.dev","action":"contact","cdata":"x","error-codes":[]}
            """;

    @RegisterExtension
    static WireMockExtension cloudflare =
            WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private final TurnstileClient client = client("secret", false);

    @Test
    void acceptsAValidTokenAndSendsWhatCloudflareNeeds() {
        answer(okJson(VALID));

        assertThatCode(() -> client.verify("token", "203.0.113.7")).doesNotThrowAnyException();
        cloudflare.verify(
                postRequestedFor(urlEqualTo(URL))
                        .withRequestBody(
                                equalToJson(
                                        """
                                        {"secret":"secret","response":"token","remoteip":"203.0.113.7"}
                                        """)));
    }

    @Test
    void rejectsAMissingOrOversizedTokenWithoutAsking() {
        answer(okJson(VALID));

        assertRejected("");
        assertRejected("t".repeat(2049));
        cloudflare.verify(0, postRequestedFor(urlEqualTo(URL)));

        assertThatCode(() -> client.verify("t".repeat(2048), "ip")).doesNotThrowAnyException();
    }

    @Test
    void rejectsATokenThatCloudflareAcceptsTwice() {
        answer(okJson(VALID));
        client.verify("token", "ip");

        assertRejected("token");
        assertThatCode(() -> client.verify("another", "ip")).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"success\":false,\"error-codes\":[\"invalid-input-response\"]}",
                "{\"success\":false,\"error-codes\":[\"timeout-or-duplicate\"]}",
                "{\"success\":false}",
                "{\"success\":true,\"hostname\":\"evil.example\",\"action\":\"contact\"}",
                "{\"success\":true,\"action\":\"contact\"}",
                "{\"success\":true,\"hostname\":\"example.pages.dev\",\"action\":\"login\"}",
                "{\"success\":true,\"hostname\":\"example.pages.dev\"}",
            })
    void rejectsTheVisitor(String body) {
        answer(okJson(body));

        assertRejected("token");
    }

    @Test
    void readsTheErrorCodesOfAClientError() {
        answer(okJson("{\"success\":false,\"error-codes\":[\"invalid-input-response\"]}").withStatus(400));

        assertRejected("token");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"missing-input-secret", "invalid-input-secret", "bad-request", "internal-error"})
    void ourErrorsAreNotTheVisitorsFault(String code) {
        answer(okJson("{\"success\":false,\"error-codes\":[\"" + code + "\"]}"));

        assertUnavailable();
    }

    @Test
    void nobodyPassesIfCloudflareFails() {
        answer(aResponse().withStatus(500));
        assertUnavailable();
        answer(aResponse().withStatus(200));
        assertUnavailable();
        answer(okJson("{broken"));
        assertUnavailable();
        answer(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));
        assertUnavailable();
        answer(okJson(VALID).withFixedDelay(1500));
        assertUnavailable();
    }

    @Test
    void theTestSecretSkipsTheChecksItCannotPass() {
        answer(okJson("{\"success\":true,\"hostname\":\"example.com\",\"error-codes\":[]}"));
        TurnstileClient dev = client(TEST_SECRET, true);

        assertThatCode(
                        () -> {
                            dev.verify("XXXX.DUMMY.TOKEN.XXXX", "ip");
                            dev.verify("XXXX.DUMMY.TOKEN.XXXX", "ip");
                        })
                .doesNotThrowAnyException();
    }

    @Test
    void doesNotStartWithAnUnsafeConfiguration() {
        assertThatThrownBy(() -> properties(TEST_SECRET, false)).hasMessageContaining("test key");
        assertThatThrownBy(() -> properties("", false)).hasMessageContaining("TURNSTILE_SECRET_KEY");
        assertThatThrownBy(
                        () -> new TurnstileProperties("http://x", "secret", Set.of(), "contact", false))
                .hasMessageContaining("TURNSTILE_HOSTNAMES");
        assertThatThrownBy(
                        () -> new TurnstileProperties("http://x", "secret", Set.of("a"), "", false))
                .hasMessageContaining("action");
        assertThat(properties("my-secret", false).toString()).doesNotContain("my-secret");
    }

    private void assertRejected(String token) {
        assertThatThrownBy(() -> client.verify(token, "ip")).isInstanceOf(VerificationException.class);
    }

    private void assertUnavailable() {
        assertThatThrownBy(() -> client.verify("token", "ip")).isInstanceOf(UnavailableException.class);
    }

    private static void answer(ResponseDefinitionBuilder response) {
        cloudflare.stubFor(post(URL).willReturn(response));
    }

    private static TurnstileProperties properties(String secret, boolean allowTestSecret) {
        return new TurnstileProperties(
                cloudflare.baseUrl(), secret, Set.of("example.pages.dev"), "contact", allowTestSecret);
    }

    private static TurnstileClient client(String secret, boolean allowTestSecret) {
        var factory =
                new JdkClientHttpRequestFactory(
                        HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build());
        factory.setReadTimeout(Duration.ofSeconds(1));
        return new TurnstileClient(
                RestClient.builder().requestFactory(factory), properties(secret, allowTestSecret));
    }
}
