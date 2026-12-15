## Conventions

### Extensions are CAS overlay auto-configurations under `com.example.cas`
All custom code is a Spring Boot `@AutoConfiguration` class in package `com.example.cas`, plus the
package-private classes it wires, in the same source file. CAS boots from its own
`CasWebApplication`, so a class is only picked up if it is listed in
`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` — a new
auto-configuration that is not listed there silently never runs.
Evidence: src/main/java/com/example/cas/*.java (3 files), META-INF/spring/...AutoConfiguration.imports (2 entries).

✅ Good:
```
com.example.cas.DeviceCredentialAutoConfiguration
com.example.cas.ThymeleafOverrideConfiguration
```

❌ Avoid:
```java
@AutoConfiguration
public class LoginPageCustomizationAutoConfiguration {
```
(present in the repo but missing from the imports file — it is dead code; see minimal-implementation.md)

### CAS beans are injected as `@Bean` method parameters, qualified where CAS has several
Dependencies reach custom code through `@Bean` method parameters and then constructor arguments —
no field injection, no `@Autowired`. CAS registers several `TicketFactory` and `PrincipalFactory`
beans, so those are always taken with `@Qualifier`; an unqualified parameter fails at startup with
an ambiguous-bean error.
Evidence: DeviceCredentialAutoConfiguration.java (`deviceCredentialFilter` bean).

✅ Good:
```java
    public FilterRegistrationBean<DeviceCredentialFilter> deviceCredentialFilter(
        TicketRegistry ticketRegistry,
        ObjectMapper objectMapper,
        DeviceCredentialStore store,
        @Qualifier("defaultTicketFactory") TicketFactory ticketFactory,
        ServicesManager servicesManager,
        @Qualifier("principalFactory") PrincipalFactory principalFactory
    ) {
```

### Custom HTTP endpoints are servlet filters, not Spring MVC controllers
Custom endpoints are a `Filter` registered via `FilterRegistrationBean` with explicit URL patterns,
a name, and an explicit order. Device-credential endpoints run at `Ordered.HIGHEST_PRECEDENCE` so
they answer before CAS's own security/webflow filters can intercept the path.
Evidence: DeviceCredentialAutoConfiguration.java, LoginPageCustomizationAutoConfiguration.java.

✅ Good:
```java
        registration.addUrlPatterns("/device-credentials/*");
        registration.setName("deviceCredentialFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
```

### Configuration lives in `application.yml` under `cas.*`; local dev is HTTP-only on purpose
All CAS settings are in `src/main/resources/application.yml`; `cas-config/` holds only runtime
secrets (JWKS, keys) and is gitignored apart from `.gitkeep`. Cookie `secure: false` and
`same-site-policy: Lax` are deliberate for the HTTP-only dev setup — flipping them breaks the OAuth
callback because the state cookie is dropped. Never commit files matching `cas-config/*.jwks|json|key|pem`.
Evidence: application.yml (`tgc`, `session-replication.cookie`), README.md "Current runtime config", .gitignore.

### State is in-memory and time comes straight from the system clock
`DeviceCredentialStore` keeps credentials and challenges in `ConcurrentHashMap`s (lost on restart),
and code reads time with `Instant.now()` / `ZonedDateTime.now(ZoneOffset.UTC)` — there is no
injected `Clock`. Any new time-dependent logic that must be unit-tested needs a `Clock` introduced
deliberately (a spec decision), not ad-hoc.
Evidence: DeviceCredentialAutoConfiguration.java (`DeviceCredentialStore`, `Instant.now().plusSeconds(120)`).

✅ Good:
```java
    private final Map<String, DeviceCredential> credentials = new ConcurrentHashMap<>();
    private final Map<String, DeviceChallenge> challenges = new ConcurrentHashMap<>();
```

### Access/refresh tokens are opaque; never switch to JWT access tokens
Access tokens are opaque `AT-...` tickets (`jwtAccessToken: false`); resource servers validate them
via CAS introspection. Only `id_token` is a JWT. This is a stated design choice, not an omission.
Evidence: services/android-demo-100.json, README.md "What is intentionally standard".

### UNKNOWN — confirm with the team: 30-second token lifetimes
Access and refresh tokens are set to `PT30S`; likely deliberate for exercising refresh on the
device, but not documented.

### Lean dependencies
_baseline default — not yet confirmed against this repo_
Keep dependencies lean; know why each major one is included (pom dependencies carry a
comment saying why — keep that up when adding one).
