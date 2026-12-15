package com.ecommerce.mcp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;

/** The Pix an order waits to be paid with: the copy-and-paste code, the QR code image and its expiry. */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record PixPaymentView(String brCode, String qrCodeBase64, String expiresAt) {}
