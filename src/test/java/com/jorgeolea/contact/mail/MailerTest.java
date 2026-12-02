package com.jorgeolea.contact.mail;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.jorgeolea.contact.error.UnavailableException;
import java.net.http.HttpClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@ExtendWith(OutputCaptureExtension.class)
class MailerTest {

    private static final ContactMail MAIL =
            new ContactMail("[Portfolio] Otro", "Text with \"quotes\"\nand <b>lines</b>", "ada@example.com");

    @RegisterExtension
    static WireMockExtension resend =
            WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void sendsPlainTextWithTheVisitorAsReplyTo() {
        resend.stubFor(post("/emails").willReturn(okJson("{\"id\":\"1\"}")));

        mailer("key", "from@example.com", "to@example.com").send(MAIL);

        resend.verify(
                postRequestedFor(urlEqualTo("/emails"))
                        .withHeader("Authorization", equalTo("Bearer key"))
                        .withRequestBody(
                                equalToJson(
                                        """
                                        {"from":"from@example.com","to":"to@example.com",
                                         "reply_to":"ada@example.com","subject":"[Portfolio] Otro",
                                         "text":"Text with \\"quotes\\"\\nand <b>lines</b>"}
                                        """)));
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 422, 429, 500})
    void aRejectionDoesNotRepeatTheAnswer(int status) {
        resend.stubFor(
                post("/emails").willReturn(aResponse().withStatus(status).withBody("ada@example.com")));

        assertThatThrownBy(() -> mailer("key", "a@example.com", "b@example.com").send(MAIL))
                .isInstanceOf(UnavailableException.class)
                .hasMessage("Resend answered " + status);
    }

    @Test
    void aBrokenConnectionMeansNotSent() {
        resend.stubFor(
                post("/emails").willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> mailer("key", "a@example.com", "b@example.com").send(MAIL))
                .isInstanceOf(UnavailableException.class)
                .hasMessageMatching("Resend did not answer: \\w+");
    }

    @ParameterizedTest
    @CsvSource({"'',a,b,RESEND_API_KEY", "key,'',b,CONTACT_FROM", "key,a,'',CONTACT_TO"})
    void doesNotStartWithoutItsConfiguration(String key, String from, String to, String variable) {
        assertThatThrownBy(() -> mailer(key, from, to)).hasMessageContaining(variable);
    }

    @Test
    void theDevelopmentMailerOnlyWritesToTheLog(CapturedOutput output) {
        new LogMailer().send(MAIL);

        assertThat(output).contains("Email not sent (dev)", MAIL.subject());
    }

    private static ResendMailer mailer(String key, String from, String to) {
        // HTTP/1.1, like the application.
        var http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        var builder = RestClient.builder().requestFactory(new JdkClientHttpRequestFactory(http));
        return new ResendMailer(builder, resend.baseUrl(), key, from, to);
    }
}
