package com.ecommerce.payment;

import com.ecommerce.gateway.CardPayment;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** What the payment page posts: the card token from the browser, the installments and the payer. */
@RegisterForReflection
public record CardPaymentRequest(
        @NotBlank @Pattern(regexp = "ctok_[A-Za-z0-9_\\-]{1,120}")
        String cardToken,

        @Min(1) @Max(12) int installments,
        @NotNull @Valid PayerRequest payer) {

    @RegisterForReflection
    public record PayerRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Pattern(regexp = "[0-9.\\-/]{11,18}") String taxId,

            @NotBlank @Pattern(regexp = "[0-9+() \\-]{10,20}")
            String cellphone) {}

    public CardPayment toCardPayment() {
        return new CardPayment(
                cardToken,
                installments,
                new CardPayment.Payer(payer.name(), payer.email(), payer.taxId(), payer.cellphone()));
    }
}
