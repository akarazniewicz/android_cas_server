---
id: 2026-12-15-challenge-eviction
title: Evict expired device challenges from DeviceCredentialStore
status: done
mode: full
created: 2026-12-15
---

# Spec: Evict expired device challenges from DeviceCredentialStore

## Problem / goal
`DeviceCredentialStore` only removes a challenge when it is presented to `verify`. Challenges that are
requested but never verified stay in memory until the JVM restarts, and because
`POST /device-credentials/challenge` is unauthenticated, anyone who knows a registered
(username, deviceId) pair can grow the map without bound. Expired challenges must be evicted.

## Clarifications
- Q: How should expired challenges be evicted? → A: Purge on `createChallenge` — remove all expired entries before storing the new one. No scheduler.
- Q: Cap the number of live challenges? → A: No cap — expiry-based eviction only; no observable HTTP change.
- Q: How does the test control time? → A: Inject `java.time.Clock` into the store (bean passes `Clock.systemUTC()`); TTL stays 120 s.
- Q: Which test dependencies to add? → A: JUnit 5 + AssertJ only; Mockito is added by the first change that mocks something.
- Q: How does the test observe eviction? → A: A package-private `pendingChallengeCount()` on the store.
- Q: Include the unbounded `credentials` map or the `token()` message leak? → A: Neither — out of scope.

## Requirements (EARS)
- FR-001 (Event): WHEN a new challenge is created, the system SHALL remove from the challenge store every challenge whose expiry instant is before the current instant, before storing the new challenge.
- FR-002 (Ubiquitous): The system SHALL take the current instant for challenge expiry computation and expiry checks from an injected `java.time.Clock`, with the production bean using `Clock.systemUTC()`.
- FR-003 (Ubiquitous): The system SHALL keep every challenge whose expiry instant is equal to or after the current instant when purging, including a challenge exactly at its expiry instant.
- FR-004 (Ubiquitous): The system SHALL continue to remove a presented challenge on its first verification attempt, whether verification succeeds or fails.
- FR-005 (Unwanted): IF a verification presents a challengeId that has expired or has already been evicted, THEN the system SHALL reject the verification (return `false`).
- FR-006 (Event): WHEN an unexpired challenge that survived a purge is verified with a valid ECDSA signature for its subject and deviceId, the system SHALL accept it (return `true`).

## Components to reuse (do not rewrite)
- `DeviceCredentialStore` (src/main/java/com/example/cas/DeviceCredentialAutoConfiguration.java) — extend in place; keep `ConcurrentHashMap` storage, `DeviceChallenge.expiresAt`, and `verify`'s remove-then-check order.
- `DeviceCredentialAutoConfiguration#deviceCredentialStore()` (same file) — the single construction site; pass the clock here.

## Design decisions

**Contract — store construction** (satisfies FR-002)
`DeviceCredentialStore(clock: Clock)` — replaces the implicit no-arg constructor; the only caller is the `deviceCredentialStore()` bean, which passes `Clock.systemUTC()`. No `Clock` bean is registered.

**Contract — eviction observability** (satisfies FR-001, FR-003)
`pendingChallengeCount() -> int` — package-private, returns the current size of the challenge map; test-facing only, not used by the filter.

## Task plan

### G1 — Reproduce the leak   ·   Dependencies: none
Files to Modify: pom.xml, src/main/java/com/example/cas/DeviceCredentialAutoConfiguration.java, src/test/java/com/example/cas/DeviceCredentialStoreTest.java
- [x] T001 Add test seams and a failing reproduction test in pom.xml, src/main/java/com/example/cas/DeviceCredentialAutoConfiguration.java, src/test/java/com/example/cas/DeviceCredentialStoreTest.java (satisfies FR-002)
  - pom.xml: add `junit-jupiter` and `assertj-core` with `<scope>test</scope>` and explicit `<version>`s (no Spring Boot parent/BOM here), each with a "why" comment per global/commenting.md.
  - Store: add the `Clock` constructor + `pendingChallengeCount()`; replace both `Instant.now()` calls in the store with `Instant.now(clock)`; bean passes `Clock.systemUTC()`. No eviction logic yet — seams only, behavior unchanged.
  - sketch: none — mechanical
  - test: `shouldEvictExpiredChallengesWhenNewChallengeIsCreated` — mutable test clock; create a challenge, advance 121 s, create another; assert `pendingChallengeCount()` is 1. MUST fail (count is 2) — record as the red reproduction.

### G2 — Purge expired challenges   ·   Dependencies: G1
Files to Modify: src/main/java/com/example/cas/DeviceCredentialAutoConfiguration.java, src/test/java/com/example/cas/DeviceCredentialStoreTest.java
- [x] T002 Purge expired challenges at creation in src/main/java/com/example/cas/DeviceCredentialAutoConfiguration.java, src/test/java/com/example/cas/DeviceCredentialStoreTest.java (satisfies FR-001, FR-003, FR-004, FR-005, FR-006)
  - Purge uses `challenges.values().removeIf(...)` (safe on `ConcurrentHashMap`); `verify` stays unchanged apart from the clock.
  - Tests use a real EC key pair signed with `SHA256withECDSA` (testing/test-writing.md); no Spring context.
  - sketch:
    ```java
    DeviceChallenge createChallenge(String subject, String deviceId) {
        // 1. now = Instant.now(clock)
        // 2. challenges.values().removeIf(c -> c.expiresAt().isBefore(now))  — strict: an entry at exactly expiresAt survives
        // 3. build the challenge as today, with expiresAt = now.plusSeconds(120)
        // 4. put + return
    }
    ```
  - test: T001's test goes green; an entry exactly at its expiry instant survives a purge (FR-003); a challenge surviving a purge verifies `true` with a valid signature (FR-006); an expired/evicted challengeId verifies `false` (FR-005); a challenge is gone after one failed attempt (FR-004).

## Out of scope
- Capping live challenges (per user+device or global) — changes the HTTP contract; not needed to fix the leak.
- Scheduled background sweep — purge-on-create bounds growth; memory held while idle is acceptable.
- The unbounded `credentials` map — only reachable with a valid bearer token.
- `token()` returning `e.getMessage()` on 500 — known violation (global/error-handling.md), separate fix.
- Mockito and Surefire configuration — not needed by this change.
- Making the 120 s TTL configurable.

## Open questions
- none

## Standards applied
- .loom/standards/global/conventions.md — introducing a `Clock` is a deliberate spec decision (made here); `@Bean` factory is the single construction site; in-memory `ConcurrentHashMap` state kept.
- .loom/standards/global/validation.md — challenges stay single-use, 120 s, bound to subject+device (FR-004, FR-005).
- .loom/standards/global/coding-style.md — change stays inside the existing `final` package-private store; 4-space indent.
- .loom/standards/global/commenting.md — new pom dependencies carry a "why" comment.
- .loom/standards/global/minimal-implementation.md — only JUnit + AssertJ added; no scheduler, no cap, no configurable TTL.
- .loom/standards/testing/test-writing.md — same-package JUnit 5 + AssertJ test, real EC keys, no CAS context boot.
- .loom/standards/build-and-test.md — verify with `mvn -Dtest=DeviceCredentialStoreTest test`, then `mvn test`.
- UNKNOWN (resolved): "no tests exist yet" — this change adds the first tests; after merge run `loom:standards-update` to turn the team-declared test entries into evidence-backed ones.

---
**Decision:** ☑ Approved (2026-12-15)  ⬜ Auto-approved (orchestrated — develop/references/autonomy.md)  ⬜ Needs revision — notes:
