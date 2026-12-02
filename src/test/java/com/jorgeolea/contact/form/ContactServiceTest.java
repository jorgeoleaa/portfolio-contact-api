package com.jorgeolea.contact.form;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jorgeolea.contact.error.InvalidContactException;
import com.jorgeolea.contact.error.UnavailableException;
import com.jorgeolea.contact.error.VerificationException;
import com.jorgeolea.contact.mail.ContactMail;
import com.jorgeolea.contact.mail.ContactMailer;
import com.jorgeolea.contact.ratelimit.RateLimiter;
import com.jorgeolea.contact.turnstile.TurnstileClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ContactServiceTest {

    private static final String IP = "203.0.113.7";
    private static final String MESSAGE = "First line.\nSecond <b>line</b> of 100 %s.";

    private final TurnstileClient turnstile = mock(TurnstileClient.class);
    private final RateLimiter rateLimiter = mock(RateLimiter.class);
    private final ContactMailer mailer = mock(ContactMailer.class);
    private final ContactService service = new ContactService(turnstile, rateLimiter, mailer);

    @BeforeEach
    void allowMails() {
        when(rateLimiter.tryConsumeMail()).thenReturn(true);
    }

    @Test
    void verifiesTheVisitorAndThenSends() {
        service.submit(request("Ada", "ada@example.com", ""), IP);

        var order = inOrder(turnstile, rateLimiter, mailer);
        order.verify(turnstile).verify("token", IP);
        order.verify(rateLimiter).tryConsumeMail();
        order.verify(mailer).send(any());

        ContactMail mail = sentMail();
        assertThat(mail.subject()).isEqualTo("[Portfolio] Oferta de trabajo");
        assertThat(mail.replyTo()).isEqualTo("ada@example.com");
        assertThat(mail.text())
                .isEqualTo(
                        "Nombre: Ada\nEmail: ada@example.com\nMotivo: Oferta de trabajo\n\n"
                                + MESSAGE
                                + "\n");
    }

    @Test
    void aNameCannotAddLinesToTheEmail() {
        service.submit(request("Ada\r\nEmail: eve@example.com x", "ada@example.com", ""), IP);

        assertThat(sentMail().text()).startsWith("Nombre: Ada Email: eve@example.com x\nEmail: ada@");
    }

    @Test
    void invalidDataStopsBeforeCallingAnyone() {
        assertThatThrownBy(() -> service.submit(request("", "ada@example.com", ""), IP))
                .isInstanceOfSatisfying(
                        InvalidContactException.class,
                        error -> assertThat(error.fields()).containsEntry("name", "required"));

        verifyNoInteractions(turnstile, rateLimiter, mailer);
    }

    @Test
    void theHoneypotDiscardsInSilence() {
        service.submit(request("Ada", "ada@example.com", "https://spam.example"), IP);

        verifyNoInteractions(turnstile, rateLimiter, mailer);
    }

    @Test
    void aRejectedVisitorDoesNotUseTheDailyLimit() {
        doThrow(new VerificationException("no")).when(turnstile).verify("token", IP);

        assertThatThrownBy(() -> service.submit(request("Ada", "ada@example.com", ""), IP))
                .isInstanceOf(VerificationException.class);
        verifyNoInteractions(rateLimiter, mailer);
    }

    @Test
    void theDailyLimitStopsTheEmail() {
        when(rateLimiter.tryConsumeMail()).thenReturn(false);

        assertThatThrownBy(() -> service.submit(request("Ada", "ada@example.com", ""), IP))
                .isInstanceOf(UnavailableException.class);
        verifyNoInteractions(mailer);
    }

    private static ContactRequest request(String name, String email, String website) {
        return new ContactRequest(name, email, "job", MESSAGE, website, "token");
    }

    private ContactMail sentMail() {
        var captor = ArgumentCaptor.forClass(ContactMail.class);
        verify(mailer).send(captor.capture());
        return captor.getValue();
    }
}
