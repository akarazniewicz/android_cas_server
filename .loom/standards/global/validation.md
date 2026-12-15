## Validation

### Required request fields go through `required(body, name)`
Every mandatory JSON field is read with `required(...)`, which rejects missing or blank values with
an `IllegalArgumentException` → `400 bad_request` (`missing <field>`). Do not read `body.get(...)`
directly for mandatory fields.
Evidence: DeviceCredentialAutoConfiguration.java (14 `required(body, …)` calls).

✅ Good:
```java
    private String required(Map<String, String> body, String name) {
        String value = body.get(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("missing " + name);
        }
        return value;
    }
```

### Identity comes from the validated token, never from the request body
On bearer-authenticated endpoints the subject is taken from the access token's principal, so a
caller cannot act on another user's devices by naming them in the body.
Evidence: DeviceCredentialAutoConfiguration.java (`register`).

✅ Good:
```java
        String subject = accessToken.getAuthentication().getPrincipal().getId();
```

### Clients and redirect URIs are checked against the service registry
Token issuance resolves the `OAuthRegisteredService` by `clientId` and rejects a `redirectUri` the
service does not match — never trust a client-supplied redirect.
Evidence: DeviceCredentialAutoConfiguration.java (`token`, `registeredService.matches(redirectUri)`).

✅ Good:
```java
        if (!registeredService.matches(redirectUri)) {
            writeJson(response, 400, Map.of("error", "invalid_redirect_uri"));
            return;
        }
```

### Challenges are single-use and short-lived
A challenge is removed on first verification attempt (success or failure) and expires after 120 s;
it is bound to the subject and deviceId it was issued for. Keep all three properties when touching
the challenge flow — each one closes a replay path.
Evidence: DeviceCredentialAutoConfiguration.java (`challenges.remove(challengeId)`, `plusSeconds(120)`).

✅ Good:
```java
        DeviceChallenge challenge = challenges.remove(challengeId);
```

### Allowlists over blocklists
_baseline default — not yet confirmed against this repo_
Define what is allowed rather than enumerating what is forbidden.
