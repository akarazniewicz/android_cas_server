## OIDC service registry

### Services are JSON files in `src/main/resources/services/`
OIDC clients are registered as JSON (`@class: org.apereo.cas.services.OidcRegisteredService`)
loaded from the classpath (`cas.service-registry.json.location: classpath:/services`). File name
follows CAS's `<name>-<id>.json` convention; collections use CAS's typed form
`["java.util.HashSet", [...]]`.
Evidence: services/android-demo-100.json, application.yml (`service-registry`).

✅ Good:
```json
  "redirectUris": ["java.util.HashSet", [
    "http://10.0.2.2:9000/smoke/callback",
    "com.example.devicetrust:/oauth2redirect",
    "com.example.devicetrust://oauth2redirect"
  ]],
```

### Public PKCE client = blank secret + `requireProofKey: true`
In CAS 7.2.1 a public mobile client is modelled by `"clientSecret": ""` plus
`"requireProofKey": true`. Do NOT set `tokenEndpointAuthenticationMethod: none` — 7.2.1 only models
explicit methods (`client_secret_post`, `client_secret_basic`) and the service fails to behave as a
public client.
Evidence: README.md "OIDC client/service used in this repo", services/android-demo-100.json.

✅ Good:
```json
  "requireProofKey": true,
```

### `serviceId` regex and `redirectUris` must list the same redirects
Both the `serviceId` regex and `redirectUris` enumerate the two custom-scheme forms
(`com.example.devicetrust:/` and `://`) and the smoke-test HTTP callback. Adding a redirect means
updating both, or authorize/token will reject it.
Evidence: services/android-demo-100.json.
