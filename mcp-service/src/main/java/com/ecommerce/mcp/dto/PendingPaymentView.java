package com.ecommerce.mcp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * What an order waits to be paid with. A Pix carries its copy-and-paste code and QR code, a card
 * carries the link of the page where the customer enters it. The link is a credential: hand it to
 * the customer only.
 */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record PendingPaymentView(
        String method, String brCode, String qrCodeBase64, String paymentUrl, String expiresAt) {}
