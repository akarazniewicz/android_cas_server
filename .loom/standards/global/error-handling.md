## Error handling

### Exceptions map to JSON errors in one place: the filter's `doFilter`
Handlers throw `IllegalArgumentException` for bad input and `SecurityException` for bad/missing
bearer tokens; `doFilter` is the single boundary that maps them to `400 bad_request` and
`401 invalid_token`. New handlers should throw these rather than writing their own error responses
for the same conditions.
Evidence: DeviceCredentialAutoConfiguration.java (`doFilter` catch blocks, `required`, `requireAccessToken`).

✅ Good:
```java
        } catch (IllegalArgumentException e) {
            writeJson(httpResponse, 400, Map.of("error", "bad_request", "message", e.getMessage()));
        } catch (SecurityException e) {
            writeJson(httpResponse, 401, Map.of("error", "invalid_token"));
        }
```

### Error bodies are `{"error": "<snake_case_code>"}`
Every error response carries a snake_case `error` code (`method_not_allowed`, `not_found`,
`device_not_registered`, `invalid_device_credential`, `invalid_redirect_uri`, …); domain failures
that are not exceptions are written directly with their specific status (403, 404).
Evidence: DeviceCredentialAutoConfiguration.java (8 distinct error codes).

✅ Good:
```java
            writeJson(response, 404, Map.of("error", "device_not_registered"));
```

### Don't leak internals in error responses
Responses must not carry exception messages from library/internal failures — in an auth server
they reveal implementation detail to unauthenticated callers. Only messages the code itself
composed for client mistakes (e.g. `missing deviceId`) may be returned. The repo has one violation.
Evidence: DeviceCredentialAutoConfiguration.java (`token` catches `Throwable` and returns `e.getMessage()`).

❌ Avoid:
```java
        } catch (Throwable e) {
            writeJson(response, 500, Map.of("error", "token_generation_failed", "message", e.getMessage()));
        }
```

### Crypto verification fails closed
Signature/key verification returns `false` on any exception instead of propagating — a malformed
key or signature is a rejection, never a 500 and never a pass.
Evidence: DeviceCredentialAutoConfiguration.java (`DeviceCredentialStore.verify`).

✅ Good:
```java
            return signature.verify(Base64.getDecoder().decode(signatureBase64));
        } catch (Exception e) {
            return false;
        }
```

### Resource cleanup
_baseline default — not yet confirmed against this repo_
Release resources via try-with-resources/finally.
