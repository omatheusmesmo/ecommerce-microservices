package com.ecommerce.gateway;

/**
 * What a customer enters on the payment page to pay with a card: the single-use token the card was
 * exchanged for in the browser, the installments, and the payer's data AbacatePay requires. None
 * of it is stored.
 */
public record CardPayment(String cardToken, int installments, Payer payer) {

    public record Payer(String name, String email, String taxId, String cellphone) {}
}
