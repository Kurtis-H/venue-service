package dev.kurtis.venues;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.parsing.Parser;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * The HTTP API over a real server and a real Postgres (Testcontainers), with REST Assured.
 * Each test uses its own city, so tests never see each other's venues.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
class VenueApiTest {

  @Value("${local.server.port}")
  int port;

  String city;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
    RestAssured.registerParser("application/problem+json", Parser.JSON); // RFC 9457 errors
    city = "City " + UUID.randomUUID();
  }

  private static String json(String name, String city, Object capacity) {
    return "{\"name\":\"" + name + "\",\"city\":\"" + city + "\",\"capacity\":" + capacity + "}";
  }

  private long create(String name, int capacity) {
    return given()
        .contentType(ContentType.JSON)
        .body(json(name, city, capacity))
        .when()
        .post("/venues")
        .then()
        .statusCode(201)
        .extract()
        .jsonPath()
        .getLong("id");
  }

  @Test
  void aCreatedVenueCanBeReadBack() {
    long id =
        given()
            .contentType(ContentType.JSON)
            .body(json("  Delta Center  ", city, 18_306))
            .when()
            .post("/venues")
            .then()
            .statusCode(201)
            .header("Location", matchesPattern("/venues/\\d+"))
            .header("ETag", "\"0\"")
            .body("name", equalTo("Delta Center"))
            .extract()
            .jsonPath()
            .getLong("id");

    given()
        .when()
        .get("/venues/{id}", id)
        .then()
        .statusCode(200)
        .header("ETag", "\"0\"")
        .body("name", equalTo("Delta Center"))
        .body("city", equalTo(city))
        .body("capacity", equalTo(18_306));
  }

  @Test
  void zeroCapacityIsRejected() {
    given()
        .contentType(ContentType.JSON)
        .body(json("Empty Room", city, 0))
        .when()
        .post("/venues")
        .then()
        .statusCode(400)
        .body("detail", containsString("capacity must be between 1 and 100000"));
  }

  @Test
  void capacityOverTheMaximumIsRejected() {
    given()
        .contentType(ContentType.JSON)
        .body(json("Too Big", city, 100_001))
        .when()
        .post("/venues")
        .then()
        .statusCode(400);
  }

  @Test
  void aVenueWithoutANameIsRejected() {
    given()
        .contentType(ContentType.JSON)
        .body("{\"city\":\"" + city + "\",\"capacity\":10}")
        .when()
        .post("/venues")
        .then()
        .statusCode(400)
        .body("detail", equalTo("name is required"));
  }

  @Test
  void anUnknownVenueIsNotFound() {
    given()
        .when()
        .get("/venues/{id}", Long.MAX_VALUE)
        .then()
        .statusCode(404)
        .body("detail", equalTo("venue " + Long.MAX_VALUE + " not found"));
  }

  @Test
  void citySearchIgnoresCase() {
    create("Eccles Theater", 2_468);

    given()
        .queryParam("city", city.toUpperCase())
        .when()
        .get("/venues")
        .then()
        .statusCode(200)
        .body("name", hasItem("Eccles Theater"));
  }

  @Test
  void aStaleUpdateIsRejectedInsteadOfOverwritingANewerOne() {
    long id = create("Kingsbury Hall", 1_900);

    // Two admins open the venue at the same time; both see version 0.
    String seenByAlice = given().get("/venues/{id}", id).then().extract().header("ETag");
    String seenByBob = given().get("/venues/{id}", id).then().extract().header("ETag");

    // Alice saves first.
    given()
        .contentType(ContentType.JSON)
        .header("If-Match", seenByAlice)
        .body("{\"capacity\":2000}")
        .when()
        .put("/venues/{id}/capacity", id)
        .then()
        .statusCode(200)
        .header("ETag", "\"1\"");

    // Bob saves from his stale copy: refused, not silently applied.
    given()
        .contentType(ContentType.JSON)
        .header("If-Match", seenByBob)
        .body("{\"capacity\":1500}")
        .when()
        .put("/venues/{id}/capacity", id)
        .then()
        .statusCode(412);

    given().get("/venues/{id}", id).then().body("capacity", equalTo(2000));
  }

  @Test
  void anUpdateWithoutIfMatchIsRefused() {
    long id = create("Rose Wagner", 500);

    given()
        .contentType(ContentType.JSON)
        .body("{\"capacity\":600}")
        .when()
        .put("/venues/{id}/capacity", id)
        .then()
        .statusCode(428);

    given().get("/venues/{id}", id).then().body("capacity", equalTo(500));
  }

  @Test
  void anUpdateIsValidatedLikeACreate() {
    long id = create("Capitol Theatre", 1_800);

    given()
        .contentType(ContentType.JSON)
        .header("If-Match", "\"0\"")
        .body("{\"capacity\":0}")
        .when()
        .put("/venues/{id}/capacity", id)
        .then()
        .statusCode(400);
  }
}
