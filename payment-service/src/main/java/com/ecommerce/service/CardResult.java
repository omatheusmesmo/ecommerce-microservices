package com.ecommerce.service;

/** How an attempt to pay by card ended, as the payment page needs to tell the customer. */
public enum CardResult {
    /** The card was charged and the payment approved. */
    APPROVED,
    /** The charge was accepted and its confirmation is on the way. */
    PROCESSING,
    /** The card was refused; another may be tried. */
    DECLINED,
    /** The card was refused and no attempts are left, so the payment was declined. */
    DECLINED_FINAL,
    /** The gateway did not say whether the card was charged, so no further attempt is accepted. */
    UNCERTAIN,
    /** The payment is no longer open: it expired, was settled, or the link is unknown. */
    CLOSED
}
