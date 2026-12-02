package com.jorgeolea.contact.form;

import com.jorgeolea.contact.ratelimit.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ContactController {

    public static final String PATH = "/api/contact";

    private final ContactService service;
    private final ClientIpResolver clientIp;

    public ContactController(ContactService service, ClientIpResolver clientIp) {
        this.service = service;
        this.clientIp = clientIp;
    }

    @PostMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    public void submit(@RequestBody ContactRequest body, HttpServletRequest request) {
        service.submit(body, clientIp.resolve(request));
    }
}
