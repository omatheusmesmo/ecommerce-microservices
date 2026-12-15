package com.ecommerce.gateway;

/** Asks the gateway where a Pix charge stands, for the cases where the webhook did not tell us. */
public interface PixStatusChecker {

    /** The status AbacatePay reports for the charge, such as PENDING, PAID or EXPIRED. */
    String statusOf(String chargeId);
}
