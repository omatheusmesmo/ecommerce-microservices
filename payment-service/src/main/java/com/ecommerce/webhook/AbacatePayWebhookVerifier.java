package com.ecommerce.webhook;

import jakarta.enterprise.context.ApplicationScoped;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Checks that a webhook really comes from AbacatePay. Two things must hold: the shared secret we
 * registered with the webhook, and the HMAC-SHA256 signature, in base64, over the raw body.
 * AbacatePay signs with its own public key, the same for every account, so the signature proves
 * the body was not altered and the secret proves who sent it. Both are compared in constant time.
 */
@ApplicationScoped
public class AbacatePayWebhookVerifier {

    private final Optional<String> secret;
    private final Optional<String> signatureKey;

    public AbacatePayWebhookVerifier(
            @ConfigProperty(name = "payment.abacatepay.webhook-secret") Optional<String> secret,
            @ConfigProperty(name = "payment.abacatepay.webhook-signature-key") Optional<String> signatureKey) {
        this.secret = secret.filter(value -> !value.isBlank());
        this.signatureKey = signatureKey.filter(value -> !value.isBlank());
    }

    public boolean isConfigured() {
        return secret.isPresent() && signatureKey.isPresent();
    }

    public boolean isAuthentic(String rawBody, String presentedSecret, String presentedSignature) {
        if (!isConfigured() || rawBody == null || presentedSecret == null || presentedSignature == null) {
            return false;
        }
        boolean secretMatches = constantTimeEquals(secret.get(), presentedSecret);
        boolean signatureMatches = constantTimeEquals(sign(rawBody), presentedSignature);
        return secretMatches && signatureMatches;
    }

    String sign(String rawBody) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signatureKey.get().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot sign the webhook body", e);
        }
    }

    private boolean constantTimeEquals(String expected, String presented) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), presented.getBytes(StandardCharsets.UTF_8));
    }
}
