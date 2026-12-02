package com.jorgeolea.contact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jorgeolea.contact.error.ApiExceptionHandler;
import com.jorgeolea.contact.mail.ContactMailer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;

/** A wrong configuration must stop the start, not fail with the first visitor. */
@ExtendWith(OutputCaptureExtension.class)
class StartupTest {

    private static final List<String> VALID =
            List.of(
                    "--server.port=0",
                    "--spring.config.import=",
                    "--ALLOWED_ORIGINS=https://example.pages.dev",
                    "--TURNSTILE_SECRET_KEY=secret",
                    "--TURNSTILE_HOSTNAMES=example.pages.dev",
                    "--RESEND_API_KEY=key",
                    "--CONTACT_TO=to@example.com");

    @Test
    void startsWithTheProductionVariables() {
        try (var context = new SpringApplicationBuilder(ContactApiApplication.class).run(args())) {
            assertThat(context.getBean(ContactMailer.class).getClass().getSimpleName())
                    .isEqualTo("ResendMailer");
        }
    }

    @Test
    void theDevelopmentProfileNeedsNoSecretsAndCreatesNoUser(CapturedOutput output) {
        try (var context =
                new SpringApplicationBuilder(ContactApiApplication.class)
                        .run("--server.port=0", "--spring.profiles.active=dev")) {
            assertThat(context.getBean(ContactMailer.class).getClass().getSimpleName())
                    .isEqualTo("LogMailer");
        }
        assertThat(output).doesNotContain("generated security password");
    }

    @ParameterizedTest
    @CsvSource({
        "ALLOWED_ORIGINS=, ALLOWED_ORIGINS",
        "ALLOWED_ORIGINS=*, ALLOWED_ORIGINS",
        "ALLOWED_ORIGINS=https://*.pages.dev, ALLOWED_ORIGINS",
        "ALLOWED_ORIGINS=https://example.pages.dev/, ALLOWED_ORIGINS",
        "ALLOWED_ORIGINS=http://example.pages.dev, ALLOWED_ORIGINS",
        "TURNSTILE_SECRET_KEY=, TURNSTILE_SECRET_KEY",
        "TURNSTILE_SECRET_KEY=1x0000000000000000000000000000000AA, test key",
        "TURNSTILE_HOSTNAMES=, TURNSTILE_HOSTNAMES",
        "RESEND_API_KEY=, RESEND_API_KEY",
        "CONTACT_TO=, CONTACT_TO",
        "TRUSTED_PROXIES=-1, TRUSTED_PROXIES",
    })
    void doesNotStartWith(String override, String message) {
        assertThatThrownBy(
                        () ->
                                new SpringApplicationBuilder(ContactApiApplication.class)
                                        .run(args("--" + override)))
                .rootCause()
                .hasMessageContaining(message);
    }

    @Test
    void anUnexpectedErrorLogsItsTypeButNotItsMessage(CapturedOutput output) {
        var handler = new ApiExceptionHandler();
        ReflectionTestUtils.invokeMethod(
                handler, "unexpected", (Exception) new IllegalStateException("ada@example.com"));

        var withoutTrace = new IllegalStateException("ada@example.com");
        withoutTrace.setStackTrace(new StackTraceElement[0]);
        ReflectionTestUtils.invokeMethod(handler, "unexpected", (Exception) withoutTrace);

        assertThat(output).contains("IllegalStateException").doesNotContain("ada@example.com");
    }

    private static String[] args(String... overrides) {
        // Spring joins repeated arguments, so an override must replace the original.
        List<String> args = new ArrayList<>(VALID);
        for (String override : overrides) {
            String name = override.substring(0, override.indexOf('=') + 1);
            args.removeIf(arg -> arg.startsWith(name));
            args.add(override);
        }
        return args.toArray(String[]::new);
    }
}
