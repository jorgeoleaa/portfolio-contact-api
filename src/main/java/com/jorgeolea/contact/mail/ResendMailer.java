package com.jorgeolea.contact.mail;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.jorgeolea.contact.error.UnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Sends through the HTTP API of Resend, because some free hosts block SMTP. */
@Component
@Profile("!dev")
class ResendMailer implements ContactMailer {

    private final RestClient client;
    private final String from;
    private final String to;

    ResendMailer(
            RestClient.Builder builder,
            @Value("${contact.mail.base-url}") String baseUrl,
            @Value("${contact.mail.api-key}") String apiKey,
            @Value("${contact.mail.from}") String from,
            @Value("${contact.mail.to}") String to) {
        Assert.hasText(apiKey, "RESEND_API_KEY is missing");
        Assert.hasText(from, "CONTACT_FROM is missing");
        Assert.hasText(to, "CONTACT_TO is missing");
        this.client =
                builder.baseUrl(baseUrl)
                        .defaultHeaders(headers -> headers.setBearerAuth(apiKey))
                        .build();
        this.from = from;
        this.to = to;
    }

    @Override
    public void send(ContactMail mail) {
        try {
            client.post()
                    .uri("/emails")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new Email(from, to, mail.replyTo(), mail.subject(), mail.text()))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException exception) {
            // Not the body: it could repeat the visitor's address.
            throw new UnavailableException("Resend answered " + exception.getStatusCode().value());
        } catch (RestClientException exception) {
            throw new UnavailableException("Resend did not answer", exception);
        }
    }

    private record Email(
            String from,
            String to,
            @JsonProperty("reply_to") String replyTo,
            String subject,
            String text) {}
}
