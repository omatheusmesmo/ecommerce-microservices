package com.ecommerce.resource;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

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
class OrderMineResourceTest {

    private static final CreateOrderRequest ORDER = new CreateOrderRequest(
            "Jane Doe",
            "jane@example.com",
            List.of(new OrderItemRequest("prod-1", "Gaming Chair", 1, new Money(new BigDecimal("850.00"), "BRL"))),
            new Money(new BigDecimal("15.00"), "BRL"),
            new Address("Av. Paulista", "1000", null, "Sao Paulo", "SP", "01310-100", "BR"),
            null);

    @Inject
    OrderService orderService;

    private String newOwner() {
        return "owner-" + UUID.randomUUID();
    }

    private Long orderOf(String owner) {
        return orderService.createOrder(ORDER, null, owner).id();
    }

    @Test
    @TestSecurity(user = "mine-alice", roles = "CUSTOMER")
    void mine_listsOnlyTheCallersOrders_newestFirst() {
        Long first = orderOf("mine-alice");
        Long second = orderOf("mine-alice");
        orderOf("mine-bob");

        given().when()
                .get("/mine")
                .then()
                .statusCode(200)
                .body("$", hasSize(2))
                .body("customerName", everyItem(is("Jane Doe")))
                .body("id[0]", is(second.intValue()))
                .body("id[1]", is(first.intValue()));
    }

    @Test
    @TestSecurity(user = "mine-carol", roles = "CUSTOMER")
    void mine_pagesTheResult() {
        orderOf("mine-carol");
        orderOf("mine-carol");
        orderOf("mine-carol");

        given().queryParam("size", 2).when().get("/mine").then().statusCode(200).body("$", hasSize(2));
        given().queryParam("size", 2)
                .queryParam("page", 1)
                .when()
                .get("/mine")
                .then()
                .statusCode(200)
                .body("$", hasSize(1));
    }

    @Test
    @TestSecurity(user = "mine-dave", roles = "CUSTOMER")
    void mine_withoutOrders_isEmpty() {
        given().when().get("/mine").then().statusCode(200).body("$", hasSize(0));
    }

    @Test
    @TestSecurity(user = "mine-erin", roles = "CUSTOMER")
    void mine_rejectsAnOutOfRangePage() {
        given().queryParam("size", 101).when().get("/mine").then().statusCode(400);
        given().queryParam("size", 0).when().get("/mine").then().statusCode(400);
        given().queryParam("page", -1).when().get("/mine").then().statusCode(400);
    }

    @Test
    @TestSecurity(user = "mine-seller", roles = "SELLER")
    void mine_isNotForSellers() {
        given().when().get("/mine").then().statusCode(403);
    }

    @Test
    void mine_requiresAuthentication() {
        given().when().get("/mine").then().statusCode(401);
    }
}
