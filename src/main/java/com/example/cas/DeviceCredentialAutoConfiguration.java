package com.example.cas;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apereo.cas.authentication.Authentication;
import org.apereo.cas.authentication.DefaultAuthenticationBuilder;
import org.apereo.cas.authentication.DefaultAuthenticationHandlerExecutionResult;
import org.apereo.cas.authentication.principal.Principal;
import org.apereo.cas.authentication.principal.PrincipalFactory;
import org.apereo.cas.authentication.principal.SimpleWebApplicationServiceImpl;
import org.apereo.cas.services.ServicesManager;
import org.apereo.cas.support.oauth.OAuth20GrantTypes;
import org.apereo.cas.support.oauth.OAuth20ResponseTypes;
import org.apereo.cas.support.oauth.services.OAuthRegisteredService;
import org.apereo.cas.ticket.TicketFactory;
import org.apereo.cas.ticket.TicketGrantingTicket;
import org.apereo.cas.ticket.TicketGrantingTicketFactory;
import org.apereo.cas.ticket.accesstoken.OAuth20AccessToken;
import org.apereo.cas.ticket.accesstoken.OAuth20AccessTokenFactory;
import org.apereo.cas.ticket.refreshtoken.OAuth20RefreshToken;
import org.apereo.cas.ticket.refreshtoken.OAuth20RefreshTokenFactory;
import org.apereo.cas.ticket.registry.TicketRegistry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@AutoConfiguration
public class DeviceCredentialAutoConfiguration {
    @Bean
    public DeviceCredentialStore deviceCredentialStore() {
        return new DeviceCredentialStore(Clock.systemUTC());
    }

    @Bean
    public FilterRegistrationBean<DeviceCredentialFilter> deviceCredentialFilter(
        TicketRegistry ticketRegistry,
        ObjectMapper objectMapper,
        DeviceCredentialStore store,
        @Qualifier("defaultTicketFactory") TicketFactory ticketFactory,
        ServicesManager servicesManager,
        @Qualifier("principalFactory") PrincipalFactory principalFactory
    ) {
        FilterRegistrationBean<DeviceCredentialFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new DeviceCredentialFilter(
            ticketRegistry, objectMapper, store, ticketFactory, servicesManager, principalFactory));
        registration.addUrlPatterns("/device-credentials/*");
        registration.setName("deviceCredentialFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}

final class DeviceCredentialFilter implements Filter {
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() {};

    private final TicketRegistry ticketRegistry;
    private final ObjectMapper objectMapper;
    private final DeviceCredentialStore store;
    private final TicketFactory ticketFactory;
    private final ServicesManager servicesManager;
    private final PrincipalFactory principalFactory;

    DeviceCredentialFilter(TicketRegistry ticketRegistry, ObjectMapper objectMapper,
                           DeviceCredentialStore store, TicketFactory ticketFactory,
                           ServicesManager servicesManager, PrincipalFactory principalFactory) {
        this.ticketRegistry = ticketRegistry;
        this.objectMapper = objectMapper;
        this.store = store;
        this.ticketFactory = ticketFactory;
        this.servicesManager = servicesManager;
        this.principalFactory = principalFactory;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
        throws IOException, ServletException {
        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;
        String path = httpRequest.getRequestURI();

        if (!"POST".equalsIgnoreCase(httpRequest.getMethod())) {
            writeJson(httpResponse, 405, Map.of("error", "method_not_allowed"));
            return;
        }

        try {
            if (path.endsWith("/register")) {
                register(httpRequest, httpResponse);
                return;
            }
            if (path.endsWith("/challenge")) {
                challenge(httpRequest, httpResponse);
                return;
            }
            if (path.endsWith("/verify")) {
                verify(httpRequest, httpResponse);
                return;
            }
            if (path.endsWith("/token")) {
                token(httpRequest, httpResponse);
                return;
            }
            writeJson(httpResponse, 404, Map.of("error", "not_found"));
        } catch (IllegalArgumentException e) {
            writeJson(httpResponse, 400, Map.of("error", "bad_request", "message", e.getMessage()));
        } catch (SecurityException e) {
            writeJson(httpResponse, 401, Map.of("error", "invalid_token"));
        }
    }

    private void register(HttpServletRequest request, HttpServletResponse response) throws IOException {
        OAuth20AccessToken accessToken = requireAccessToken(request);
        Map<String, String> body = readBody(request);
        String deviceId = required(body, "deviceId");
        String publicKey = required(body, "publicKey");
        String subject = accessToken.getAuthentication().getPrincipal().getId();

        store.register(subject, deviceId, publicKey);
        writeJson(response, 200, Map.of(
            "deviceId", deviceId,
            "subject", subject,
            "status", "registered"
        ));
    }

    private void challenge(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Map<String, String> body = readBody(request);
        String username = required(body, "username");
        String deviceId = required(body, "deviceId");
        DeviceCredentialStore.DeviceCredential credential = store.find(username, deviceId);
        if (credential == null) {
            writeJson(response, 404, Map.of("error", "device_not_registered"));
            return;
        }

        DeviceCredentialStore.DeviceChallenge challenge = store.createChallenge(username, deviceId);
        writeJson(response, 200, Map.of(
            "challengeId", challenge.challengeId(),
            "challenge", challenge.challengeBase64()
        ));
    }

    private void verify(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Map<String, String> body = readBody(request);
        String username = required(body, "username");
        String deviceId = required(body, "deviceId");
        String challengeId = required(body, "challengeId");
        String signature = required(body, "signature");

        boolean verified = store.verify(username, deviceId, challengeId, signature);
        writeJson(response, verified ? 200 : 403, Map.of(
            "verified", verified,
            "status", verified ? "verified" : "rejected"
        ));
    }

    @SuppressWarnings("unchecked")
    private void token(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Map<String, String> body = readBody(request);
        String username = required(body, "username");
        String deviceId = required(body, "deviceId");
        String challengeId = required(body, "challengeId");
        String signature = required(body, "signature");
        String clientId = required(body, "clientId");
        String redirectUri = required(body, "redirectUri");

        if (!store.verify(username, deviceId, challengeId, signature)) {
            writeJson(response, 403, Map.of("error", "invalid_device_credential"));
            return;
        }

        OAuthRegisteredService registeredService = servicesManager.getAllServices().stream()
            .filter(s -> s instanceof OAuthRegisteredService)
            .map(s -> (OAuthRegisteredService) s)
            .filter(s -> clientId.equals(s.getClientId()))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("unknown client_id: " + clientId));

        if (!registeredService.matches(redirectUri)) {
            writeJson(response, 400, Map.of("error", "invalid_redirect_uri"));
            return;
        }

        try {
            Principal principal = principalFactory.createPrincipal(username);

            Authentication authn = DefaultAuthenticationBuilder.newInstance()
                .setPrincipal(principal)
                .setAuthenticationDate(ZonedDateTime.now(ZoneOffset.UTC))
                .addSuccess("DeviceCredentialHandler",
                    new DefaultAuthenticationHandlerExecutionResult("DeviceCredentialHandler", principal))
                .build();

            SimpleWebApplicationServiceImpl service = new SimpleWebApplicationServiceImpl();
            service.setId(redirectUri);
            service.setOriginalUrl(redirectUri);

            TicketGrantingTicketFactory tgtFactory = (TicketGrantingTicketFactory)
                ticketFactory.get(TicketGrantingTicket.class);
            TicketGrantingTicket tgt = tgtFactory.create(authn, service);
            ticketRegistry.addTicket(tgt);

            OAuth20AccessTokenFactory atFactory = (OAuth20AccessTokenFactory)
                ticketFactory.get(OAuth20AccessToken.class);
            OAuth20AccessToken at = atFactory.create(
                service, authn, tgt,
                registeredService.getScopes(),
                null,
                clientId,
                Map.of(),
                OAuth20ResponseTypes.CODE,
                OAuth20GrantTypes.AUTHORIZATION_CODE
            );
            ticketRegistry.addTicket(at);

            Map<String, Object> resp = new HashMap<>();
            resp.put("access_token", at.getId());
            resp.put("token_type", "Bearer");
            resp.put("expires_in", at.getExpirationPolicy().getTimeToLive());

            if (registeredService.isGenerateRefreshToken()) {
                OAuth20RefreshTokenFactory rtFactory = (OAuth20RefreshTokenFactory)
                    ticketFactory.get(OAuth20RefreshToken.class);
                OAuth20RefreshToken rt = rtFactory.create(
                    service, authn, tgt,
                    registeredService.getScopes(),
                    null,
                    clientId,
                    Map.of(),
                    OAuth20ResponseTypes.CODE,
                    OAuth20GrantTypes.AUTHORIZATION_CODE
                );
                ticketRegistry.addTicket(rt);
                resp.put("refresh_token", rt.getId());
            }

            writeJson(response, 200, resp);
        } catch (Throwable e) {
            writeJson(response, 500, Map.of("error", "token_generation_failed", "message", e.getMessage()));
        }
    }

    private OAuth20AccessToken requireAccessToken(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new SecurityException("missing bearer token");
        }
        String tokenId = authorization.substring("Bearer ".length()).trim();
        OAuth20AccessToken accessToken = ticketRegistry.getTicket(tokenId, OAuth20AccessToken.class);
        if (accessToken == null || accessToken.isExpired()) {
            throw new SecurityException("invalid bearer token");
        }
        return accessToken;
    }

    private Map<String, String> readBody(HttpServletRequest request) throws IOException {
        return objectMapper.readValue(request.getInputStream(), STRING_MAP);
    }

    private String required(Map<String, String> body, String name) {
        String value = body.get(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("missing " + name);
        }
        return value;
    }

    private void writeJson(HttpServletResponse response, int status, Map<String, ?> body) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}

final class DeviceCredentialStore {
    private final SecureRandom random = new SecureRandom();
    private final Map<String, DeviceCredential> credentials = new ConcurrentHashMap<>();
    private final Map<String, DeviceChallenge> challenges = new ConcurrentHashMap<>();
    private final Clock clock;

    DeviceCredentialStore(Clock clock) {
        this.clock = clock;
    }

    void register(String subject, String deviceId, String publicKeyBase64) {
        credentials.put(key(subject, deviceId), new DeviceCredential(subject, deviceId, publicKeyBase64));
    }

    DeviceCredential find(String subject, String deviceId) {
        return credentials.get(key(subject, deviceId));
    }

    DeviceChallenge createChallenge(String subject, String deviceId) {
        Instant now = Instant.now(clock);
        challenges.values().removeIf(c -> c.expiresAt().isBefore(now));
        byte[] challenge = new byte[32];
        random.nextBytes(challenge);
        DeviceChallenge deviceChallenge = new DeviceChallenge(
            UUID.randomUUID().toString(),
            subject,
            deviceId,
            Base64.getEncoder().encodeToString(challenge),
            now.plusSeconds(120)
        );
        challenges.put(deviceChallenge.challengeId(), deviceChallenge);
        return deviceChallenge;
    }

    boolean verify(String subject, String deviceId, String challengeId, String signatureBase64) {
        DeviceCredential credential = credentials.get(key(subject, deviceId));
        DeviceChallenge challenge = challenges.remove(challengeId);
        if (credential == null || challenge == null || challenge.expiresAt().isBefore(Instant.now(clock))) {
            return false;
        }
        if (!subject.equals(challenge.subject()) || !deviceId.equals(challenge.deviceId())) {
            return false;
        }

        try {
            PublicKey publicKey = KeyFactory.getInstance("EC").generatePublic(
                new X509EncodedKeySpec(Base64.getDecoder().decode(credential.publicKeyBase64()))
            );
            Signature signature = Signature.getInstance("SHA256withECDSA");
            signature.initVerify(publicKey);
            signature.update(Base64.getDecoder().decode(challenge.challengeBase64()));
            return signature.verify(Base64.getDecoder().decode(signatureBase64));
        } catch (Exception e) {
            return false;
        }
    }

    int pendingChallengeCount() {
        return challenges.size();
    }

    private String key(String subject, String deviceId) {
        return subject + '\n' + deviceId;
    }

    record DeviceCredential(String subject, String deviceId, String publicKeyBase64) {}

    record DeviceChallenge(String challengeId, String subject, String deviceId, String challengeBase64,
                           Instant expiresAt) {}
}
