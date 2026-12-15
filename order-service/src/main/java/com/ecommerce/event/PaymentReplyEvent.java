package com.ecommerce.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;

/** The one field every payment reply carries. */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record PaymentReplyEvent(long orderId) {}
