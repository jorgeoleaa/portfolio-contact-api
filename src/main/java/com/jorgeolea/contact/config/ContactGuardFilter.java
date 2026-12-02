package com.jorgeolea.contact.config;

import com.jorgeolea.contact.ratelimit.ClientIpResolver;
import com.jorgeolea.contact.ratelimit.RateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rejects excess before any other work: first too many attempts, then bodies that are too big. It
 * runs after CORS, so the website can read these answers.
 */
class ContactGuardFilter extends OncePerRequestFilter {

    /** The longest valid message fits with room to spare, even with every character escaped. */
    static final int MAX_BODY_BYTES = 16 * 1024;

    private final RateLimiter rateLimiter;
    private final ClientIpResolver clientIp;

    ContactGuardFilter(RateLimiter rateLimiter, ClientIpResolver clientIp) {
        this.rateLimiter = rateLimiter;
        this.clientIp = clientIp;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Duration wait = rateLimiter.tryConsume(clientIp.resolve(request));
        if (wait.isPositive()) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(wait.toSeconds() + 1));
            reject(response, HttpStatus.TOO_MANY_REQUESTS, "rate_limit");
            return;
        }

        // Counts what arrives, because Content-Length can be missing.
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            reject(response, HttpStatus.CONTENT_TOO_LARGE, "validation");
            return;
        }

        chain.doFilter(new BufferedRequest(request, body), response);
    }

    private static void reject(HttpServletResponse response, HttpStatus status, String code)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter()
                .write("{\"status\":%d,\"code\":\"%s\"}".formatted(status.value(), code));
    }

    private static class BufferedRequest extends HttpServletRequestWrapper {

        private final ByteArrayInputStream body;

        BufferedRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = new ByteArrayInputStream(body);
        }

        @Override
        public ServletInputStream getInputStream() {
            return new ServletInputStream() {
                @Override
                public int read() {
                    return body.read();
                }

                @Override
                public int read(byte[] target, int offset, int length) {
                    return body.read(target, offset, length);
                }

                @Override
                public boolean isFinished() {
                    return body.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException();
                }
            };
        }
    }
}
