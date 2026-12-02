package com.jorgeolea.contact.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Finds the visitor's address. Each proxy appends to X-Forwarded-For the address that called it, so
 * only the last entries can be trusted: anything before them was written by the visitor.
 */
@Component
public class ClientIpResolver {

    private static final String OCTET = "(25[0-5]|2[0-4]\\d|1?\\d?\\d)";
    private static final Pattern IPV4 = Pattern.compile(OCTET + "(\\." + OCTET + "){3}");
    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F:.]*:[0-9a-fA-F:.]*");

    private final int trustedProxies;

    public ClientIpResolver(RateLimitProperties properties) {
        this.trustedProxies = properties.trustedProxies();
    }

    public String resolve(HttpServletRequest request) {
        List<String> chain =
                Collections.list(request.getHeaders("X-Forwarded-For")).stream()
                        .flatMap(header -> Arrays.stream(header.split(",")))
                        .map(String::strip)
                        .toList();

        int index = chain.size() - trustedProxies;
        if (trustedProxies == 0 || index < 0) return request.getRemoteAddr();

        String candidate = chain.get(index);
        return parse(candidate) == null ? request.getRemoteAddr() : candidate;
    }

    /** One home usually has a whole IPv6 /64, so all its addresses share the limit. */
    static String rateLimitKey(String ip) {
        InetAddress address = parse(ip);
        if (address == null) return ip;

        byte[] bytes = address.getAddress();
        if (bytes.length == 4) return address.getHostAddress();

        Arrays.fill(bytes, 8, 16, (byte) 0);
        try {
            return InetAddress.getByAddress(bytes).getHostAddress() + "/64";
        } catch (UnknownHostException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** The patterns only let literals through, so this never makes a DNS query. */
    private static InetAddress parse(String ip) {
        if (!IPV4.matcher(ip).matches() && !IPV6.matcher(ip).matches()) return null;
        try {
            return InetAddress.getByName(ip);
        } catch (UnknownHostException invalid) {
            return null;
        }
    }
}
