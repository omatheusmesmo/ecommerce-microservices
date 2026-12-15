package com.ecommerce.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

@QuarkusTest
class CryptoUtilTest {

    @Test
    void encrypt_thenDecrypt_returnsOriginalData() {
        String plaintext = "sensitive-data-123";

        String encrypted = CryptoUtil.encrypt(plaintext);

        assertNotEquals(plaintext, encrypted);
        assertEquals(plaintext, CryptoUtil.decrypt(encrypted));
    }

    @Test
    void hashPassword_thenVerify_succeedsForCorrectPassword() {
        String password = "correct-horse-battery-staple";

        String hash = CryptoUtil.hashPassword(password);

        assertTrue(CryptoUtil.verifyPassword(password, hash));
    }

    @Test
    void verifyPassword_failsForIncorrectPassword() {
        String hash = CryptoUtil.hashPassword("correct-horse-battery-staple");

        assertTrue(!CryptoUtil.verifyPassword("wrong-password", hash));
    }

    @Test
    void hashToken_isDeterministic() {
        String token = "some-refresh-token";

        assertEquals(CryptoUtil.hashToken(token), CryptoUtil.hashToken(token));
    }

    @Test
    void stableSubject_isTheSameForTheSameUserEveryTime() {
        assertEquals(CryptoUtil.stableSubject("4217"), CryptoUtil.stableSubject("4217"));
    }

    @Test
    void stableSubject_differsBetweenUsersAndDoesNotRevealTheUserId() {
        String first = CryptoUtil.stableSubject("4217");
        String second = CryptoUtil.stableSubject("4218");

        assertNotEquals(first, second);
        assertFalse(first.contains("4217"));
    }
}
