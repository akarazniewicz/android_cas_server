package com.example.cas;

import org.junit.jupiter.api.Test;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceCredentialStoreTest {
    private static final String SUBJECT = "alice";
    private static final String DEVICE_ID = "device-1";

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-15T10:00:00Z"));
    private final DeviceCredentialStore store = new DeviceCredentialStore(clock);

    @Test
    void shouldEvictExpiredChallengesWhenNewChallengeIsCreated() {
        store.createChallenge(SUBJECT, DEVICE_ID);
        clock.advance(Duration.ofSeconds(121));

        store.createChallenge(SUBJECT, DEVICE_ID);

        assertThat(store.pendingChallengeCount()).isEqualTo(1);
    }

    @Test
    void shouldKeepChallengeExactlyAtItsExpiryInstantWhenPurging() {
        store.createChallenge(SUBJECT, DEVICE_ID);
        clock.advance(Duration.ofSeconds(120));

        store.createChallenge(SUBJECT, DEVICE_ID);

        assertThat(store.pendingChallengeCount()).isEqualTo(2);
    }

    @Test
    void shouldAcceptValidSignatureForChallengeThatSurvivedPurge() throws GeneralSecurityException {
        KeyPair keyPair = registerDevice();
        DeviceCredentialStore.DeviceChallenge survivor = store.createChallenge(SUBJECT, DEVICE_ID);
        clock.advance(Duration.ofSeconds(60));
        store.createChallenge(SUBJECT, DEVICE_ID);

        boolean verified = store.verify(SUBJECT, DEVICE_ID, survivor.challengeId(), sign(keyPair, survivor));

        assertThat(verified).isTrue();
    }

    @Test
    void shouldRejectValidSignatureWhenChallengeWasEvicted() throws GeneralSecurityException {
        KeyPair keyPair = registerDevice();
        DeviceCredentialStore.DeviceChallenge evicted = store.createChallenge(SUBJECT, DEVICE_ID);
        clock.advance(Duration.ofSeconds(121));
        store.createChallenge(SUBJECT, DEVICE_ID);

        boolean verified = store.verify(SUBJECT, DEVICE_ID, evicted.challengeId(), sign(keyPair, evicted));

        assertThat(verified).isFalse();
    }

    @Test
    void shouldRejectValidSignatureWhenChallengeHasExpired() throws GeneralSecurityException {
        KeyPair keyPair = registerDevice();
        DeviceCredentialStore.DeviceChallenge expired = store.createChallenge(SUBJECT, DEVICE_ID);
        clock.advance(Duration.ofSeconds(121));

        boolean verified = store.verify(SUBJECT, DEVICE_ID, expired.challengeId(), sign(keyPair, expired));

        assertThat(verified).isFalse();
    }

    @Test
    void shouldRemoveChallengeAfterOneFailedAttempt() throws GeneralSecurityException {
        KeyPair keyPair = registerDevice();
        KeyPair otherKeyPair = generateKeyPair();
        DeviceCredentialStore.DeviceChallenge challenge = store.createChallenge(SUBJECT, DEVICE_ID);

        boolean firstAttempt = store.verify(SUBJECT, DEVICE_ID, challenge.challengeId(), sign(otherKeyPair, challenge));

        assertThat(firstAttempt).isFalse();
        assertThat(store.pendingChallengeCount()).isZero();
        assertThat(store.verify(SUBJECT, DEVICE_ID, challenge.challengeId(), sign(keyPair, challenge))).isFalse();
    }

    private KeyPair registerDevice() throws GeneralSecurityException {
        KeyPair keyPair = generateKeyPair();
        store.register(SUBJECT, DEVICE_ID, Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded()));
        return keyPair;
    }

    private static KeyPair generateKeyPair() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(256);
        return generator.generateKeyPair();
    }

    private static String sign(KeyPair keyPair, DeviceCredentialStore.DeviceChallenge challenge)
        throws GeneralSecurityException {
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(keyPair.getPrivate());
        signature.update(Base64.getDecoder().decode(challenge.challengeBase64()));
        return Base64.getEncoder().encodeToString(signature.sign());
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }
}
