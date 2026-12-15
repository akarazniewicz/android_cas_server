## Test writing

### UNKNOWN — confirm with the team: no tests exist yet
The repo has no `src/test` and no test dependencies; the only automated check is
`smoke-cas-flow.sh` against a running server (see build-and-test.md).

### JUnit 5 + AssertJ + Mockito, plain unit tests
_team-declared — not yet observed in this repo_
Tests are JUnit 5 classes in `src/test/java/com/example/cas/` (same package, so package-private
classes like `DeviceCredentialStore` and `DeviceCredentialFilter` are testable directly), named
`<ClassUnderTest>Test`, asserting with AssertJ and doubling CAS collaborators (`TicketRegistry`,
`ServicesManager`, factories) with Mockito. Do not boot the CAS Spring context in unit tests —
it is slow and needs the full overlay.

✅ Good:
```java
@Test
void shouldRejectReusedChallenge() {
    assertThat(store.verify(user, device, challengeId, sig)).isTrue();
    assertThat(store.verify(user, device, challengeId, sig)).isFalse();
}
```

### Crypto tests use real EC keys
_team-declared — not yet observed in this repo_
Generate a real `EC` key pair in the test (`KeyPairGenerator.getInstance("EC")`) and sign with
`SHA256withECDSA` rather than mocking signature verification — the verification path is the thing
under test.

### Names state scenario and expectation
_baseline default — not yet confirmed against this repo_
e.g. `shouldReturn404WhenDeviceNotRegistered`.
