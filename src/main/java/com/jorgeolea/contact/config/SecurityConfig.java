package com.jorgeolea.contact.config;

import com.jorgeolea.contact.form.ContactController;
import com.jorgeolea.contact.ratelimit.ClientIpResolver;
import com.jorgeolea.contact.ratelimit.RateLimiter;
import jakarta.servlet.DispatcherType;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.util.Assert;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CorsConfigurationSource corsConfigurationSource,
            RateLimiter rateLimiter,
            ClientIpResolver clientIp)
            throws Exception {
        return http
                // Without cookies or sessions there is nothing a forged request could reuse.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .addFilterAfter(new ContactGuardFilter(rateLimiter, clientIp), CorsFilter.class)
                .authorizeHttpRequests(
                        requests ->
                                requests.dispatcherTypeMatchers(DispatcherType.ERROR)
                                        .permitAll()
                                        .requestMatchers(HttpMethod.POST, ContactController.PATH)
                                        .permitAll()
                                        .requestMatchers(HttpMethod.GET, "/actuator/health")
                                        .permitAll()
                                        .anyRequest()
                                        .denyAll())
                .headers(
                        headers ->
                                headers.contentSecurityPolicy(
                                                csp ->
                                                        csp.policyDirectives(
                                                                "default-src 'none'; frame-ancestors 'none'"))
                                        .referrerPolicy(
                                                referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
                                        // TLS ends at the proxy, so the app always sees plain HTTP.
                                        .httpStrictTransportSecurity(
                                                hsts ->
                                                        hsts.requestMatcher(
                                                                AnyRequestMatcher.INSTANCE)))
                .build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${contact.allowed-origins}") List<String> origins) {
        Assert.notEmpty(origins, "ALLOWED_ORIGINS is missing");
        for (String origin : origins) {
            Assert.isTrue(
                    origin.matches("https://[a-z0-9.-]+(:\\d+)?|http://localhost(:\\d+)?"),
                    () -> "ALLOWED_ORIGINS has an invalid origin: " + origin);
        }

        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("POST"));
        cors.setAllowedHeaders(List.of(HttpHeaders.CONTENT_TYPE));
        cors.setExposedHeaders(List.of(HttpHeaders.RETRY_AFTER));
        cors.setMaxAge(Duration.ofHours(1));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration(ContactController.PATH, cors);
        return source;
    }

    /** Nobody logs in. Without this bean, Spring Boot would create a user with a password. */
    @Bean
    AuthenticationManager authenticationManager() {
        return authentication -> {
            throw new AuthenticationServiceException("Authentication is not supported");
        };
    }
}
