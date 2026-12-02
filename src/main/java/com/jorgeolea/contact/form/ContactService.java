package com.jorgeolea.contact.form;

import com.jorgeolea.contact.error.InvalidContactException;
import com.jorgeolea.contact.error.UnavailableException;
import com.jorgeolea.contact.mail.ContactMail;
import com.jorgeolea.contact.mail.ContactMailer;
import com.jorgeolea.contact.ratelimit.RateLimiter;
import com.jorgeolea.contact.turnstile.TurnstileClient;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ContactService {

    private static final Logger log = LoggerFactory.getLogger(ContactService.class);

    private final TurnstileClient turnstile;
    private final RateLimiter rateLimiter;
    private final ContactMailer mailer;

    public ContactService(TurnstileClient turnstile, RateLimiter rateLimiter, ContactMailer mailer) {
        this.turnstile = turnstile;
        this.rateLimiter = rateLimiter;
        this.mailer = mailer;
    }

    public void submit(ContactRequest request, String clientIp) {
        Map<String, String> errors = ContactValidator.validate(request);
        if (!errors.isEmpty()) throw new InvalidContactException(errors);

        // The bot gets the same answer as a person, so it has no reason to try something else.
        if (!request.website().isEmpty()) {
            log.info("Message discarded by the honeypot");
            return;
        }

        turnstile.verify(request.turnstileToken(), clientIp);

        if (!rateLimiter.tryConsumeMail()) {
            throw new UnavailableException("Daily limit of emails reached");
        }

        mailer.send(toMail(request));
        log.info("Message sent");
    }

    private static ContactMail toMail(ContactRequest request) {
        String reason = ContactReason.of(request.reason()).orElseThrow().label();
        // One line only, so a name cannot imitate the other lines of the email.
        String name = request.name().replaceAll("[\\p{Cntrl}\\u0085\\u2028\\u2029]+", " ");
        String text =
                """
                Nombre: %s
                Email: %s
                Motivo: %s

                %s
                """
                        .formatted(name, request.email(), reason, request.message());
        return new ContactMail("[Portfolio] " + reason, text, request.email());
    }
}
