package com.jorgeolea.contact;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/** The whole application over real HTTP. Only Cloudflare and Resend are simulated. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class ContactApiTest {

    private static final String ORIGIN = "https://example.pages.dev";
    private static final String MESSAGE = "A message that is long enough.";
    private static final String SITEVERIFY = "/turnstile/v0/siteverify";
    private static final AtomicInteger visitors = new AtomicInteger();

    @RegisterExtension
    static WireMockExtension services =
            WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @LocalServerPort int port;

    private final HttpClient http =
            HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    /** A different address for each test, so they do not share the limit. */
    private final String ip = "198.51.100." + visitors.incrementAndGet();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("contact.allowed-origins", () -> ORIGIN);
        registry.add("contact.turnstile.base-url", services::baseUrl);
        registry.add("contact.turnstile.secret", () -> "turnstile-secret");
        registry.add("contact.turnstile.hostnames", () -> "example.pages.dev");
        registry.add("contact.mail.base-url", services::baseUrl);
        registry.add("contact.mail.api-key", () -> "resend-key");
        registry.add("contact.mail.from", () -> "from@example.com");
        registry.add("contact.mail.to", () -> "to@example.com");
        registry.add("contact.rate-limit.trusted-proxies", () -> "1");
    }

    @BeforeEach
    void everythingWorks() {
        services.stubFor(
                post(SITEVERIFY)
                        .willReturn(
                                okJson(
                                        """
                                        {"success":true,"hostname":"example.pages.dev","action":"contact"}
                                        """)));
        services.stubFor(post("/emails").willReturn(okJson("{\"id\":\"1\"}")));
    }

    @Test
    void sendsTheMessageWithoutLoggingPersonalData(CapturedOutput output) throws Exception {
        var response = submit(body(Map.of()));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(header(response, "Access-Control-Allow-Origin")).isEqualTo(ORIGIN);
        services.verify(
                postRequestedFor(urlEqualTo("/emails"))
                        .withRequestBody(matchingJsonPath("$.reply_to")));
        services.verify(
                postRequestedFor(urlEqualTo(SITEVERIFY))
                        .withRequestBody(matchingJsonPath("$.remoteip")));
        assertThat(output)
                .contains("Message sent")
                .doesNotContain("Ada", "ada@example.com", MESSAGE, ip, "resend-key");
    }

    @Test
    void invalidFieldsComeBackWithTheirCode() throws Exception {
        var response = submit(body(Map.of("email", "nope", "message", "short")));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(header(response, "Content-Type")).isEqualTo("application/problem+json");
        assertThat(response.body())
                .contains("\"code\":\"validation\"", "\"email\":\"email\"", "\"message\":\"tooShort\"");
        assertNothingSent();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "[]", "{broken", "{\"name\":{}}", "{\"admin\":true}"})
    void aBodyThatIsNotAFormIsRejectedWithoutDetails(String json) throws Exception {
        var response = submit(json);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("validation").doesNotContain("jackson", "admin");
        assertNothingSent();
    }

    @Test
    void onlyJsonIsAccepted() throws Exception {
        var request = request().setHeader("Content-Type", "text/plain");
        var response = send(request.POST(BodyPublishers.ofString(body(Map.of()))));

        assertThat(response.statusCode()).isEqualTo(415);
        assertNothingSent();
    }

    @Test
    void theHoneypotAnswersLikeASuccess() throws Exception {
        var response = submit(body(Map.of("website", "https://spam.example")));

        assertThat(response.statusCode()).isEqualTo(200);
        assertNothingSent();
        services.verify(0, postRequestedFor(urlEqualTo(SITEVERIFY)));
    }

    @Test
    void aRejectedTokenSendsNothing() throws Exception {
        services.stubFor(
                post(SITEVERIFY)
                        .willReturn(
                                okJson(
                                        """
                                        {"success":false,"error-codes":["timeout-or-duplicate"]}
                                        """)));
        var response = submit(body(Map.of()));

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.body()).contains("\"code\":\"verification\"");
        assertNothingSent();
    }

    @Test
    void theSameTokenSendsOnlyOneMessage() throws Exception {
        String body = body(Map.of());

        assertThat(submit(body).statusCode()).isEqualTo(200);
        assertThat(submit(body).statusCode()).isEqualTo(403);
        services.verify(1, postRequestedFor(urlEqualTo("/emails")));
    }

    @ParameterizedTest
    @ValueSource(strings = {SITEVERIFY, "/emails"})
    void aProviderFailureIsTemporaryForTheVisitor(String url) throws Exception {
        services.stubFor(post(url).willReturn(aResponse().withStatus(500).withBody("secret detail")));
        var response = submit(body(Map.of()));

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body())
                .contains("\"code\":\"unavailable\"")
                .doesNotContain("secret detail", "Resend", "Turnstile");
    }

    @Test
    void aSlowProviderDoesNotBlockTheVisitor() throws Exception {
        services.stubFor(post(SITEVERIFY).willReturn(okJson("{}").withFixedDelay(8_000)));
        long start = System.nanoTime();

        assertThat(submit(body(Map.of())).statusCode()).isEqualTo(503);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(7));
    }

    @Test
    void tooManyAttemptsGetA429ThatTheBrowserCanRead() throws Exception {
        for (int i = 0; i < 5; i++) assertThat(submit("{}").statusCode()).isEqualTo(400);
        // A forged address on the left does not give a new limit.
        var response =
                send(
                        request()
                                .setHeader("X-Forwarded-For", "1.2.3.4, " + ip)
                                .POST(BodyPublishers.ofString(body(Map.of()))));

        assertThat(response.statusCode()).isEqualTo(429);
        assertThat(response.body()).contains("\"code\":\"rate_limit\"");
        assertThat(Integer.parseInt(header(response, "Retry-After"))).isBetween(1, 121);
        assertThat(header(response, "Access-Control-Allow-Origin")).isEqualTo(ORIGIN);
        assertThat(header(response, "Access-Control-Expose-Headers")).contains("Retry-After");
        assertNothingSent();
    }

    @Test
    void aHugeBodyIsRejectedWithOrWithoutContentLength() throws Exception {
        String huge = body(Map.of("message", "a".repeat(17_000)));
        byte[] bytes = huge.getBytes(StandardCharsets.UTF_8);

        assertThat(submit(huge).statusCode()).isEqualTo(413);
        var chunked = BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(bytes));
        assertThat(send(request().POST(chunked)).statusCode()).isEqualTo(413);
        assertNothingSent();
    }

    @Test
    void theLongestValidMessageFits() throws Exception {
        assertThat(submit(body(Map.of("message", "€".repeat(2000)))).statusCode()).isEqualTo(200);
    }

    @Test
    void anotherWebsiteCannotUseTheApi() throws Exception {
        var response =
                send(
                        request()
                                .setHeader("Origin", "https://evil.example")
                                .POST(BodyPublishers.ofString(body(Map.of()))));

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        assertNothingSent();
    }

    @ParameterizedTest
    @CsvSource({
        "https://example.pages.dev, POST, content-type, 200",
        "https://evil.example, POST, content-type, 403",
        "https://preview.example.pages.dev, POST, content-type, 403",
        "http://example.pages.dev, POST, content-type, 403",
        "null, POST, content-type, 403",
        "https://example.pages.dev, DELETE, content-type, 403",
        "https://example.pages.dev, POST, x-other, 403",
    })
    void preflight(String origin, String method, String headers, int status) throws Exception {
        for (int i = 0; i < 6; i++) { // More than the limit: preflights do not count.
            var response =
                    send(
                            request()
                                    .setHeader("Origin", origin)
                                    .header("Access-Control-Request-Method", method)
                                    .header("Access-Control-Request-Headers", headers)
                                    .method("OPTIONS", BodyPublishers.noBody()));

            assertThat(response.statusCode()).isEqualTo(status);
            assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
            assertThat(response.headers().firstValue("Access-Control-Allow-Origin").isPresent())
                    .isEqualTo(status == 200);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "GET, /api/contact",
        "PUT, /api/contact",
        "DELETE, /api/contact",
        "GET, /",
        "GET, /error",
        "GET, /login",
        "GET, /actuator",
        "GET, /actuator/env",
        "GET, /actuator/health/liveness",
        "POST, /actuator/health",
        "POST, /api/contact/",
        "POST, /api/other",
    })
    void everythingElseIsForbidden(String method, String path) throws Exception {
        var response =
                send(
                        HttpRequest.newBuilder(uri(path))
                                .header("X-Forwarded-For", ip)
                                .method(method, BodyPublishers.noBody()));

        assertThat(response.statusCode()).isEqualTo(403);
    }

    @Test
    void healthIsPublicWithoutDetailsAndWithSecurityHeaders() throws Exception {
        var response = send(HttpRequest.newBuilder(uri("/actuator/health")));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("UP").doesNotContain("components", "diskSpace");
        assertThat(header(response, "Content-Security-Policy")).contains("default-src 'none'");
        assertThat(header(response, "Strict-Transport-Security")).contains("max-age=31536000");
        assertThat(header(response, "X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(header(response, "X-Frame-Options")).isEqualTo("DENY");
        assertThat(header(response, "Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(header(response, "Cache-Control")).contains("no-store");
        assertThat(response.headers().firstValue("Server")).isEmpty();
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
    }

    private void assertNothingSent() {
        services.verify(0, postRequestedFor(urlEqualTo("/emails")));
    }

    /** A valid form with a new token, plus the given changes. */
    private static String body(Map<String, String> changes) {
        Map<String, String> data =
                new HashMap<>(
                        Map.of(
                                "name", "Ada",
                                "email", "ada@example.com",
                                "reason", "job",
                                "message", MESSAGE,
                                "website", "",
                                "turnstileToken", UUID.randomUUID().toString()));
        data.putAll(changes);
        return JsonMapper.shared().writeValueAsString(data);
    }

    private HttpResponse<String> submit(String json) throws Exception {
        return send(request().POST(BodyPublishers.ofString(json)));
    }

    private HttpRequest.Builder request() {
        return HttpRequest.newBuilder(uri("/api/contact"))
                .header("Origin", ORIGIN)
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", ip);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return http.send(request.build(), BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static String header(HttpResponse<String> response, String name) {
        return response.headers().firstValue(name).orElse("");
    }
}
