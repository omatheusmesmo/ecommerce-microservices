package com.ecommerce.gateway.abacatepay;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

/** The AbacatePay v2 API. The key goes in the Authorization header as a bearer token. */
@RegisterRestClient(configKey = "abacatepay")
@Path("/v2/transparents")
public interface AbacatePayClient {

    @POST
    @Path("/create")
    ChargeResponse create(@HeaderParam("Authorization") String authorization, CreateChargeRequest request);

    @GET
    @Path("/check")
    ChargeResponse check(@HeaderParam("Authorization") String authorization, @QueryParam("id") String chargeId);
}
