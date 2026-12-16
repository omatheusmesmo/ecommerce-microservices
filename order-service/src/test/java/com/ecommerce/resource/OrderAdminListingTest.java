package com.ecommerce.resource;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

import com.ecommerce.dto.CreateOrderRequest;
import com.ecommerce.dto.OrderItemRequest;
import com.ecommerce.service.OrderService;
import com.ecommerce.valueobject.Address;
import com.ecommerce.valueobject.Money;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestHTTPEndpoint(OrderResource.class)
@TestSecurity(user = "admin-lister", roles = "ADMIN")
class OrderAdminListingTest {

    @Inject
    OrderService orderService;

    private Long orderOf(String email) {
        CreateOrderRequest request = new CreateOrderRequest(
                "Jane Doe",
                email,
                List.of(new OrderItemRequest("prod-1", "Gaming Chair", 1, new Money(new BigDecimal("850.00"), "BRL"))),
                new Money(new BigDecimal("15.00"), "BRL"),
                new Address("Av. Paulista", "1000", null, "Sao Paulo", "SP", "01310-100", "BR"),
                null);
        return orderService
                .createOrder(request, null, "owner-" + UUID.randomUUID())
                .id();
    }

    @Test
    void list_returnsTheNewestOrderFirst_andOnlyAPage() {
        orderOf("admin-list-1@example.com");
        Long newest = orderOf("admin-list-2@example.com");

        given().queryParam("size", 1)
                .when()
                .get()
                .then()
                .statusCode(200)
                .body("$", hasSize(1))
                .body("id[0]", is(newest.intValue()));
    }

    @Test
    void list_withoutAPageSize_isCappedAtTheDefaultPage() {
        given().when().get().then().statusCode(200).body("size()", lessThanOrEqualTo(20));
    }

    @Test
    void byCustomer_pagesTheOrdersOfThatCustomerNewestFirst() {
        String email = "admin-by-customer-" + UUID.randomUUID() + "@example.com";
        Long first = orderOf(email);
        Long second = orderOf(email);
        Long third = orderOf(email);
        orderOf("someone-else@example.com");

        given().queryParam("size", 2)
                .when()
                .get("/customer/" + email)
                .then()
                .statusCode(200)
                .body("$", hasSize(2))
                .body("id[0]", is(third.intValue()))
                .body("id[1]", is(second.intValue()));
        given().queryParam("size", 2)
                .queryParam("page", 1)
                .when()
                .get("/customer/" + email)
                .then()
                .statusCode(200)
                .body("$", hasSize(1))
                .body("id[0]", is(first.intValue()));
    }

    @Test
    void byStatus_listsOnlyThatStatus() {
        orderOf("admin-by-status@example.com");

        given().queryParam("size", 50)
                .when()
                .get("/status/PENDING")
                .then()
                .statusCode(200)
                .body("status", everyItem(is("PENDING")))
                .body("size()", lessThanOrEqualTo(50));
    }

    @Test
    void thePageAndSizeAreChecked() {
        given().queryParam("size", 101).when().get().then().statusCode(400);
        given().queryParam("page", -1).when().get().then().statusCode(400);
        given().queryParam("size", 0).when().get("/status/PENDING").then().statusCode(400);
        given().queryParam("size", 500)
                .when()
                .get("/customer/a@example.com")
                .then()
                .statusCode(400);
    }
}
