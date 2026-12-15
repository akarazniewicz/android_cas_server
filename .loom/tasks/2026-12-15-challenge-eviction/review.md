| Standard | Applies? | Reasoning (from the diff) |
|---|---|---|
| build-and-test.md | yes | pom.xml gains the first test dependencies; adds `src/test` run by `mvn test` / `mvn -B verify` |
| global/conventions.md | yes | adds an injected `Clock` to `DeviceCredentialStore`, replacing `Instant.now()`; the standard requires this to be a deliberate spec decision (the spec records it) |
| global/coding-style.md | yes | edits the package-private `final` store: new `private final` field set in the constructor, new method |
| global/error-handling.md | no | no error paths or HTTP status mapping change; `verify` still fails closed and only its time source changes |
| global/validation.md | yes | touches the challenge lifecycle (expiry, single-use removal) that the "Challenges are single-use and short-lived" rule governs |
| global/commenting.md | yes | adds pom dependencies, which need a "why" comment |
| global/minimal-implementation.md | yes | adds a constructor and `pendingChallengeCount()`; each must have a caller |
| backend/device-credentials-api.md | no | endpoint shape, dispatch and the register/challenge/verify flow are unchanged; only the store's internals behind `/challenge` change |
| backend/oidc-services.md | no | no services/*.json or OIDC client changes |
| frontend/login-ui.md | no | no templates, CSS or messages touched |
| testing/test-writing.md | yes | adds `DeviceCredentialStoreTest` |

## Review: local diff `main` vs working tree (bugfix/challenge-eviction): pom.xml, DeviceCredentialAutoConfiguration.java, DeviceCredentialStoreTest.java
Summary: 0 BLOCKER, 0 MAJOR, 2 MINOR — recommendation: MERGE
Standards: 7 applicable / 7 in reading log / gaps: none

Spec check (FR-001..FR-006):
- FR-001: `createChallenge` purges with `challenges.values().removeIf(c -> c.expiresAt().isBefore(now))` before `put`. Covered by `shouldEvictExpiredChallengesWhenNewChallengeIsCreated`.
- FR-002: constructor takes a `Clock`, the bean passes `Clock.systemUTC()`, and both former `Instant.now()` calls now use `Instant.now(clock)`. No other `Instant.now()` remains in the store.
- FR-003: the strict `isBefore` keeps a challenge at exactly its expiry instant. This matches `verify`'s own `isBefore` check, so purge and verify agree on the boundary. Covered by `shouldKeepChallengeExactlyAtItsExpiryInstantWhenPurging`.
- FR-004: the remove-then-check order in `verify` is unchanged. Covered by `shouldRemoveChallengeAfterOneFailedAttempt`.
- FR-005: both expired and evicted challenges are covered by tests.
- FR-006: covered by `shouldAcceptValidSignatureForChallengeThatSurvivedPurge`, which uses a real EC P-256 key with `SHA256withECDSA`.
- Scope: matches the spec. No cap, no scheduler, no configurable TTL, no Mockito. Verify is green (6 tests).

### BLOCKER
none

### MAJOR
none

### MINOR
- src/main/java/com/example/cas/DeviceCredentialAutoConfiguration.java:322: the purge scans the whole challenge map on every `createChallenge`. `/challenge` is unauthenticated (it only needs a known username/deviceId), so a flood at R req/s keeps about 120·R live entries and every request scans all of them, which makes CPU cost grow with R². The spec accepts this trade-off and it is far better than unbounded growth. If it ever shows up under load, run the purge at most once per second (keep a `lastPurge` instant) or add the per-device cap the spec ruled out of scope.
- .loom/standards (conventions.md "no injected `Clock`"; build-and-test.md / test-writing.md "add JUnit, AssertJ **and Mockito**", "no tests exist yet"): these entries are now stale or contradicted by this approved change. This is not a code defect. After merge, run `loom:standards-update` so the standards match the repo: Clock-injected store, JUnit 5 + AssertJ present, Mockito deferred until first needed.

Recommendation: GO (MERGE)
