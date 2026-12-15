# Work log — 2026-12-15-challenge-eviction

## G1 — Reproduce the leak

- T001 (FR-002): Added the test dependencies `org.junit.jupiter:junit-jupiter:5.14.5` and `org.assertj:assertj-core:3.27.7` to pom.xml with `<scope>test</scope>`, explicit versions and "why" comments. Maven 3.9.9 uses surefire 3.2.5 by default, which runs JUnit Platform, so no plugin was added. `DeviceCredentialStore` now takes a `Clock` in its constructor. Both `Instant.now()` calls became `Instant.now(clock)`. The bean passes `Clock.systemUTC()`. Added package-private `pendingChallengeCount()`. Behavior is unchanged: there is no eviction logic yet.
- Red reproduction: `com.example.cas.DeviceCredentialStoreTest#shouldEvictExpiredChallengesWhenNewChallengeIsCreated` fails at DeviceCredentialStoreTest.java:27 with `expected: 1 but was: 2`. The expired challenge stays in the map after 121 s and a second `createChallenge`. G2 is expected to turn this green.
- Verify: `mvn -B verify` (run-verify.sh) compiles main and test sources. The build is RED only because of this intended failure.
- Note: offline (`-o`) resolution failed for the new JUnit artifacts. The first online run downloaded them, and later `-o` runs should work.
- Deviation: the test uses a small private `MutableClock extends Clock` inside the test class rather than Mockito, because the spec adds only JUnit and AssertJ.

## Standards reading log
### From spec
- .loom/standards/global/conventions.md: introducing `Clock` is the spec's deliberate decision. The `@Bean` factory is the single construction site and passes `Clock.systemUTC()`. No `Clock` bean is registered.
- .loom/standards/global/commenting.md: each new pom dependency has a "why" XML comment.
- .loom/standards/global/coding-style.md: changes stay inside the `final` package-private store. The constructor sets a `private final` field. 4-space indent.
- .loom/standards/global/minimal-implementation.md: only JUnit and AssertJ were added (no Mockito, which is not needed yet). `pendingChallengeCount()` has a caller (the test).
- .loom/standards/testing/test-writing.md: same-package JUnit 5 + AssertJ test named `DeviceCredentialStoreTest` with a `should...When...` method name. No CAS context boot.
- .loom/standards/build-and-test.md: ran `mvn -Dtest=DeviceCredentialStoreTest test` and `mvn -B verify`. Java 21-compatible code only.
### From INDEX triggers
- .loom/standards/INDEX.md: map used to pick the files above (all also listed in the spec).
### Discovered during execution
- none

## G2 — Purge expired challenges

- T002 (FR-001, FR-003, FR-004, FR-005, FR-006): `DeviceCredentialStore.createChallenge` reads `now = Instant.now(clock)` once. It then runs `challenges.values().removeIf(c -> c.expiresAt().isBefore(now))`, which is safe on `ConcurrentHashMap`, and computes `expiresAt = now.plusSeconds(120)`. The comparison is strict, so a challenge at exactly its expiry instant is kept. `verify` is unchanged.
- Tests added to `DeviceCredentialStoreTest`. They reuse `MutableClock` and use real EC P-256 keys with `SHA256withECDSA`. No Spring context is booted.
  - `shouldKeepChallengeExactlyAtItsExpiryInstantWhenPurging` (FR-003): +120 s, then a new challenge. Count is 2. This test guards the strict `isBefore` comparison.
  - `shouldAcceptValidSignatureForChallengeThatSurvivedPurge` (FR-006): +60 s, then a purge, then a valid signature. Result is `true`.
  - `shouldRejectValidSignatureWhenChallengeWasEvicted` (FR-005): +121 s, then a purge evicts the challenge. A valid signature returns `false`.
  - `shouldRejectValidSignatureWhenChallengeHasExpired` (FR-005): +121 s with no purge. A valid signature returns `false`.
  - `shouldRemoveChallengeAfterOneFailedAttempt` (FR-004): a wrong-key signature returns `false` and the count drops to 0. A retry with the right key then returns `false`.
- TDD note: only the reproduction test was red before the change. The FR-004/005/006 tests characterize behavior that already existed and must survive the purge. The FR-003 test passes trivially without a purge but fails under a non-strict (`!isAfter`) purge.
- Verify: `mvn -o test` ran 6 tests with 0 failures (BUILD SUCCESS). `run-verify.sh` (`mvn -B verify`) is GREEN.

## Standards reading log (G2)
### From spec
- .loom/standards/global/validation.md: challenges stay single-use (`remove` in `verify` is untouched), keep the 120 s lifetime, and stay bound to subject and device. FR-004 and FR-005 tests cover this.
- .loom/standards/global/minimal-implementation.md: the change is two lines in `createChallenge`. No new methods or classes.
- .loom/standards/global/coding-style.md: change stays inside the package-private `final` store. 4-space indent.
### From INDEX triggers
- .loom/standards/testing/test-writing.md: writing tests (T002). Same-package JUnit 5 + AssertJ. Real `EC` key pair signed with `SHA256withECDSA`. No CAS context. Test names follow `should...When...`.
- .loom/standards/build-and-test.md: ran `mvn -o test` and `mvn -B verify` (via run-verify.sh).
### Discovered during execution
- none
