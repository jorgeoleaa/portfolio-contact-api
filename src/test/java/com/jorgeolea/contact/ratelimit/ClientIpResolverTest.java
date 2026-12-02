package com.jorgeolea.contact.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientIpResolverTest {

    private static final String PROXY = "10.0.0.1";

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                // Without trusted proxies the header is ignored.
                "0 | 1.1.1.1            | 10.0.0.1",
                // What the visitor forged stays on the left.
                "1 | 203.0.113.7        | 203.0.113.7",
                "1 | 1.1.1.1, 203.0.113.7 | 203.0.113.7",
                "2 | 1.1.1.1, 203.0.113.7, 198.51.100.2 | 203.0.113.7",
                "2 | 203.0.113.7, 198.51.100.2 | 203.0.113.7",
                // Fewer entries than proxies: somebody skipped one.
                "2 | 203.0.113.7        | 10.0.0.1",
                "1 | 2001:db8::1        | 2001:db8::1",
                "1 | example.com        | 10.0.0.1",
                "1 | 999.1.1.1          | 10.0.0.1",
                "1 | 203.0.113.7:80     | 10.0.0.1",
                "1 | 1:2:3              | 10.0.0.1",
            })
    void readsOnlyWhatTrustedProxiesWrote(int proxies, String header, String expected) {
        assertThat(resolve(proxies, header)).isEqualTo(expected);
    }

    @Test
    void joinsRepeatedHeadersAndWorksWithoutThem() {
        assertThat(resolve(1, "1.1.1.1", "203.0.113.7")).isEqualTo("203.0.113.7");
        assertThat(resolve(1)).isEqualTo(PROXY);
    }

    @ParameterizedTest
    @CsvSource({
        "203.0.113.7, 203.0.113.7",
        "::ffff:203.0.113.7, 203.0.113.7",
        "2001:db8:1:2:3:4:5:6, 2001:db8:1:2:0:0:0:0/64",
        "2001:db8:1:2::9, 2001:db8:1:2:0:0:0:0/64",
        "2001:db8:1:3::9, 2001:db8:1:3:0:0:0:0/64",
    })
    void groupsIpv6ByNetwork(String ip, String key) {
        assertThat(ClientIpResolver.rateLimitKey(ip)).isEqualTo(key);
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "", "fe80::1%eth0"})
    void keepsWhatIsNotAnAddress(String value) {
        assertThat(ClientIpResolver.rateLimitKey(value)).isEqualTo(value);
    }

    private static String resolve(int proxies, String... headers) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr(PROXY);
        for (String header : headers) request.addHeader("X-Forwarded-For", header);
        return new ClientIpResolver(new RateLimitProperties(proxies, 5, 20, 50)).resolve(request);
    }
}
