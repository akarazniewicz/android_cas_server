## Device credentials API

### Endpoint shape: `POST /device-credentials/<action>` with JSON bodies
All device-credential endpoints are `POST` under `/device-credentials/`, dispatched in `doFilter`
by path suffix (`/register`, `/challenge`, `/verify`, `/token`). Any other method gets
`405 method_not_allowed`, any other suffix `404 not_found`. Adding a non-POST endpoint therefore
requires changing the method guard first.
Evidence: DeviceCredentialAutoConfiguration.java (`doFilter`).

✅ Good:
```java
            if (path.endsWith("/challenge")) {
                challenge(httpRequest, httpResponse);
                return;
            }
```

### Flow: register (bearer) → challenge → sign → verify/token
1. App logs in via normal OIDC code+PKCE flow, then `POST /device-credentials/register`
   with `Authorization: Bearer AT-…` and `{deviceId, publicKey}` (Base64 X.509 EC public key).
   The subject comes from the token.
2. Later, unauthenticated: `POST /challenge {username, deviceId}` → `{challengeId, challenge}`
   (32 random bytes, Base64, valid 120 s).
3. Device signs the decoded challenge bytes with `SHA256withECDSA` using its private key.
4. `POST /verify {username, deviceId, challengeId, signature}` → `{verified: true}` (200) or 403;
   or `POST /token {…same, clientId, redirectUri}` → `{access_token, token_type: "Bearer",
   expires_in, refresh_token?}` — a TGT plus opaque AT (and RT if the service has
   `generateRefreshToken: true`) minted directly through CAS ticket factories.
Evidence: DeviceCredentialAutoConfiguration.java (`register`, `challenge`, `verify`, `token`, `DeviceCredentialStore.verify`).

### Tokens are minted through CAS factories and registered in the `TicketRegistry`
Never construct ticket IDs by hand: get the typed factory from the qualified `TicketFactory`,
create the ticket, then `ticketRegistry.addTicket(...)` — an unregistered ticket fails introspection.
Evidence: DeviceCredentialAutoConfiguration.java (`token`).

✅ Good:
```java
            TicketGrantingTicketFactory tgtFactory = (TicketGrantingTicketFactory)
                ticketFactory.get(TicketGrantingTicket.class);
            TicketGrantingTicket tgt = tgtFactory.create(authn, service);
            ticketRegistry.addTicket(tgt);
```

### Bearer tokens are resolved from the registry and checked for expiry
Bearer-protected endpoints call `requireAccessToken(request)`, which looks the `AT-…` id up in
the `TicketRegistry` as `OAuth20AccessToken` and rejects missing or expired tokens.
Evidence: DeviceCredentialAutoConfiguration.java (`requireAccessToken`).

✅ Good:
```java
        OAuth20AccessToken accessToken = ticketRegistry.getTicket(tokenId, OAuth20AccessToken.class);
        if (accessToken == null || accessToken.isExpired()) {
            throw new SecurityException("invalid bearer token");
        }
```
