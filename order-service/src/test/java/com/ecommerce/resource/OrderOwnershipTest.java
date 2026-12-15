package com.ecommerce.resource;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.ecommerce.dto.CreateOrderRequest;
import com.ecommerce.dto.OrderItemRequest;
import com.ecommerce.entity.Order;
import com.ecommerce.service.OrderService;
import com.ecommerce.valueobject.Address;
import com.ecommerce.valueobject.Money;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestHTTPEndpoint(OrderResource.class)
@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
class OrderOwnershipTest {

    private static final CreateOrderRequest ORDER = new CreateOrderRequest(
            "Jane Doe",
            "jane@example.com",
            List.of(new OrderItemRequest("prod-1", "Gaming Chair", 1, new Money(new BigDecimal("850.00"), "BRL"))),
            new Money(new BigDecimal("15.00"), "BRL"),
            new Address("Av. Paulista", "1000", null, "Sao Paulo", "SP", "01310-100", "BR"),
            null);

    @Inject
    OrderService orderService;

    private Long orderOf(String owner) {
        return orderService.createOrder(ORDER, null, owner).id();
    }

    private String statusOf(Long id) {
        return QuarkusTransaction.requiringNew()
                .call(() -> Order.<Order>findById(id).status.name());
    }

    @Test
    @TestSecurity(user = "alice", roles = "CUSTOMER")
    void findById_ofTheCallersOwnOrder_isAllowed() {
        Long id = orderOf("alice");

        given().when().get("/{id}", id).then().statusCode(200).body("id", is(id.intValue()));
    }

    @Test
    @TestSecurity(user = "bob", roles = "CUSTOMER")
    void findById_ofAnotherCustomersOrder_isReportedAsNotFound() {
        Long id = orderOf("alice");

        given().when().get("/{id}", id).then().statusCode(404);
    }

    @Test
    @TestSecurity(user = "admin1", roles = "ADMIN")
    void findById_asAdmin_seesAnyOrder() {
        Long id = orderOf("alice");

        given().when().get("/{id}", id).then().statusCode(200);
    }

    @Test
    @TestSecurity(user = "bob", roles = "CUSTOMER")
    void cancel_ofAnotherCustomersOrder_isReportedAsNotFoundAndLeavesTheOrderAlone() {
        Long id = orderOf("alice");

        given().when().patch("/{id}/cancel", id).then().statusCode(404);

        assertEquals("PENDING", statusOf(id));
    }

    @Test
    @TestSecurity(user = "alice", roles = "CUSTOMER")
    void cancel_ofTheCallersOwnOrder_isAllowed() {
        Long id = orderOf("alice");

        given().when().patch("/{id}/cancel", id).then().statusCode(200);
    }

    @Test
    @TestSecurity(user = "alice", roles = "CUSTOMER")
    void createOrder_recordsTheCallerAsTheOwner() {
        Integer id = given().contentType(ContentType.JSON)
                .body(ORDER)
                .when()
                .post()
                .then()
                .statusCode(201)
                .extract()
                .path("id");

        String owner = QuarkusTransaction.requiringNew().call(() -> Order.<Order>findById(id.longValue()).ownerSubject);
        assertEquals("alice", owner);
    }

    @Test
    void createOrder_withAnIdempotencyKeyAnotherCustomerUsed_isRejected() {
        String key = UUID.randomUUID().toString();
        Long first = orderService.createOrder(ORDER, key, "alice").id();

        assertEquals(first, orderService.createOrder(ORDER, key, "alice").id());
        assertThrows(IllegalArgumentException.class, () -> orderService.createOrder(ORDER, key, "bob"));
    }

    private static final String SHARED_KEY = UUID.randomUUID().toString();
    private static Integer aliceOrderId;

    private io.restassured.response.ValidatableResponse postWithSharedKey() {
        return given().contentType(ContentType.JSON)
                .header("Idempotency-Key", SHARED_KEY)
                .body(ORDER)
                .when()
                .post()
                .then();
    }

    @Test
    @org.junit.jupiter.api.Order(1)
    @TestSecurity(user = "alice", roles = "CUSTOMER")
    void sharedKey_firstUseByAlice_createsHerOrder() {
        aliceOrderId = postWithSharedKey().statusCode(201).extract().path("id");
    }

    @Test
    @org.junit.jupiter.api.Order(2)
    @TestSecurity(user = "bob", roles = "CUSTOMER")
    void sharedKey_sameKeyFromBob_doesNotReturnAlicesOrder() {
        io.restassured.response.Response response =
                postWithSharedKey().extract().response();
        String body = response.asString();
        System.out.println("BOB-STATUS=" + response.statusCode() + " REPLAYED=" + response.header("Idempotent-Replayed")
                + " BODY=" + body);

        assertNotNull(aliceOrderId);
        assertFalse(
                body.contains("\"id\":" + aliceOrderId),
                "bob received alice's order through the idempotency replay: " + body);
    }
}
