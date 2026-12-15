## Coding style

### One public auto-configuration per file, collaborators as `final` package-private classes
Each source file has one `public` `@AutoConfiguration` class; the filter, store and helper classes
it wires live in the same file as `final class` with package-private visibility, so the public
surface of the module is only the auto-configurations Spring must see.
Evidence: DeviceCredentialAutoConfiguration.java (`DeviceCredentialFilter`, `DeviceCredentialStore`),
LoginPageCustomizationAutoConfiguration.java (`LoginPageFilter`, `CapturingResponseWrapper`).

✅ Good:
```java
final class DeviceCredentialStore {
    private final SecureRandom random = new SecureRandom();
```

### Immutable value types are records
Value carriers are Java `record`s nested in the class that owns them; fields of service classes are
`private final` and set in the constructor.
Evidence: DeviceCredentialAutoConfiguration.java (`DeviceCredential`, `DeviceChallenge`).

✅ Good:
```java
    record DeviceCredential(String subject, String deviceId, String publicKeyBase64) {}
```

### JSON responses are built from `Map.of` and written with the shared `ObjectMapper`
Endpoint responses are `Map.of(...)` (or a `HashMap` when entries are conditional) passed to one
`writeJson(response, status, body)` helper that sets status, `application/json` and UTF-8 — no DTO
classes for responses. Request bodies are read as `Map<String, String>`.
Evidence: DeviceCredentialAutoConfiguration.java (`writeJson`, `readBody`, `STRING_MAP`).

✅ Good:
```java
        writeJson(response, 200, Map.of(
            "deviceId", deviceId,
            "subject", subject,
            "status", "registered"
        ));
```

### Formatting: 4-space indent, match the surrounding file
No formatter is configured; code uses 4-space indentation and continuation lines indented 4 spaces.
Match the file you are editing exactly.
Evidence: src/main/java/com/example/cas/*.java; no Spotless/Checkstyle/.editorconfig in repo.

### No dead code
_baseline default — not yet confirmed against this repo_
Remove unused imports, commented-out blocks and orphaned classes instead of leaving them behind.

### DRY within reason
_baseline default — not yet confirmed against this repo_
Extract logic repeated 3+ times; don't abstract two coincidentally similar lines.
