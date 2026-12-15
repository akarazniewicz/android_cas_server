# Exploration — Evict expired device challenges

## TL;DR
The leak is real. `DeviceCredentialStore.challenges` (a `ConcurrentHashMap`) is only ever removed from in
`verify` (`challenges.remove(challengeId)`), so any challenge never presented to `/verify` or `/token`
lives until JVM restart. `/device-credentials/challenge` is unauthenticated: anyone who knows a
registered (username, deviceId) pair can grow the map without bound. All logic is in one file;
no tests or test dependencies exist yet.

## Forced Decisions
- Single-use removal in `verify` (remove on first attempt, success or failure) MUST stay — it is the
  replay protection required by `global/validation.md`.
- Bugfix type ⇒ a reproducing test must fail before any fix code ⇒ the first JUnit/AssertJ test
  dependencies must be added to `pom.xml` (with a "why" comment, `global/commenting.md`).
- Expiry is hardcoded (`Instant.now().plusSeconds(120)`) with no `Clock`; a unit test of expiry without
  sleeping 120 s needs an injectable time source and/or TTL — `global/conventions.md` says introducing a
  `Clock` is a deliberate spec decision.

## Open Questions / Risks
- INTENT: expiry-based cleanup only, or also a cap per (subject, deviceId) / global cap? A cap changes
  observable behavior (an older unexpired challengeId could be dropped → 403), purge-only does not.
- INTENT: eviction mechanism — purge on access (in `createChallenge` and/or `verify`) vs scheduled sweep
  (needs `@EnableScheduling` or a managed executor; nothing in the repo to reuse).
- INTENT: how the test controls time — inject `java.time.Clock` (constructor, `Clock.systemUTC()` default
  in the bean) and/or a TTL parameter.
- How the test observes eviction — `challenges` is private; needs a package-private size/accessor or an
  assertion via behavior.
- Out of scope unless chosen: the `credentials` map is also unbounded (only reachable with a valid bearer
  token); `token()` leaks `e.getMessage()` (known violation, unrelated).
- Risk: `mvn test` may need network to resolve new test artifacts (CAS repos in pom).

## Findings

### Relevant code — `src/main/java/com/example/cas/DeviceCredentialAutoConfiguration.java`
- Bean `deviceCredentialStore()` L52-57: `new DeviceCredentialStore()`, no args; injected into the filter
  bean (L59-75). No other `new DeviceCredentialStore()` in the repo.
- `DeviceCredentialStore` L301-359: maps L303-304; `createChallenge` L314-326 (32 random bytes, UUID id,
  `expiresAt = Instant.now().plusSeconds(120)`, unconditional `put`); `verify` L328-349.
- `verify` order: credential lookup → `challenges.remove(challengeId)` → null/expired check
  (`expiresAt().isBefore(Instant.now())`) → subject/deviceId binding check → ECDSA verify (fails closed).

### Callers & observable behavior
- `createChallenge` ← `DeviceCredentialFilter.challenge()` (L161): 200 `{challengeId, challenge}` or 404
  `device_not_registered`.
- `verify` ← `verify()` (L175): 200/403 `{verified, status}`; ← `token()` (L192): 403
  `invalid_device_credential` on false.
- Purging expired entries changes no HTTP response: an expired id already yields false → 403, and an
  evicted id yields false (null) → 403.

### Time / scheduling
- Time sources: `Instant.now()` L322, L331; `ZonedDateTime.now(ZoneOffset.UTC)` L214. No `Clock`,
  `@EnableScheduling`, `@Scheduled` or `TaskScheduler` in `src/`.

### Test landscape
- No `src/test`, no test deps in pom. Target: `src/test/java/com/example/cas/DeviceCredentialStoreTest.java`
  (same package — class is package-private `final`). Run: `mvn -Dtest=DeviceCredentialStoreTest test`.
- Standards (`testing/test-writing.md`, team-declared): JUnit 5 + AssertJ + Mockito, no CAS context boot,
  real EC keys for crypto.

### Options (facts, no choice made)
1. Purge on access — `challenges.values().removeIf(expired)` in `createChallenge`/`verify`: no threads,
   no HTTP change, bounds attacker-driven growth; O(n) per call; memory not released while idle.
2. Scheduled sweep — constant request cost, frees memory when idle; needs scheduling/lifecycle plumbing,
   harder to test.
3. Cap per (subject, deviceId) or global — hard memory bound; visible behavior change; needs keyed index.
4. Injected `Clock` (+ default `Clock.systemUTC()` in bean) — makes expiry unit-testable.
5. TTL as constructor parameter/constant instead of literal 120 — orthogonal, helps tests.
