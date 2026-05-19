# Android CAS Server (Minimal, Idiomatic CAS)

This module is a minimal CAS 7 OIDC Authorization Server setup for Android OAuth/OIDC testing.

## What is intentionally standard

- CAS is the OIDC Provider / OAuth Authorization Server.
- Client flow is Authorization Code (with PKCE for mobile/public client).
- `id_token` is JWT (standard OIDC).
- `access_token` is opaque `AT-...` (still standard OAuth token format; OAuth does not require JWT access tokens).
- API/resource side should validate opaque tokens via CAS introspection (or CAS-native token services), not by local JWT parsing.

## Current runtime config

- CAS URL: `http://10.0.2.2:9000`
- OIDC issuer: `http://10.0.2.2:9000/oidc`
- Static users: `demo/demo123`, `dan/dan123`
- Service registry: JSON from `src/main/resources/services`

HTTP-only local dev cookie settings (required so callback state survives):

- `cas.tgc.secure: false`
- `cas.tgc.same-site-policy: Lax`
- `cas.authn.oauth.session-replication.cookie.secure: false`
- `cas.authn.oauth.session-replication.cookie.same-site-policy: Lax`

## OIDC client/service used in this repo

File: `src/main/resources/services/android-demo-100.json`

- `clientId`: `android-demo-client`
- `clientSecret`: blank (public client in this CAS 7.2 setup)
- `requireProofKey`: `true`
- `applicationType`: `native`
- Redirect URIs:
  - `com.example.devicetrust://oauth2redirect`
  - `com.example.devicetrust:/oauth2redirect`
  - `http://10.0.2.2:9000/smoke/callback`
- Scopes: `openid profile offline_access`
- Grants: `authorization_code refresh_token`
- `generateRefreshToken: true`
- `jwtAccessToken: false` (opaque access token by design)

Do not set `tokenEndpointAuthenticationMethod: none` in this CAS 7.2.1 JSON service. CAS 7.2.1 only models explicit token endpoint methods such as `client_secret_post` and `client_secret_basic`; a public PKCE client is represented here by a blank `clientSecret` plus `requireProofKey: true`.

## Smoke script

Script: `./smoke-cas-flow.sh`

### Baseline mode (HTTP callback)

```bash
cd android_cas_server
./smoke-cas-flow.sh
```

Expected:
- redirect to `/smoke/callback?code=...&state=...`
- token response contains `access_token` + `id_token`
- request uses PKCE because the registered service requires it

### Android mode (custom scheme + PKCE + offline_access)

```bash
cd android_cas_server
MODE=android ./smoke-cas-flow.sh
```

Expected:
- redirect to `com.example.devicetrust://oauth2redirect?code=...&state=...`
- token response contains `access_token` + `id_token` + `refresh_token`
- access token may be `AT-...` (opaque), which is valid.

## Notes on WebAuthn

WebAuthn in CAS is an authentication/MFA mechanism, separate from OAuth token shape. Using CAS WebAuthn does not require JWT access tokens. OAuth/OIDC semantics remain standard.
