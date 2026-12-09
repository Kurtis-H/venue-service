package dev.kurtis.venues;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.parsing.Parser;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
  void aNameOrCityWithAControlCharacterIsRefusedNotA500() {
    // Found by the generated-input scan (Dec 2026): JSON can carry a NUL (\\u0000),
    // Java keeps it, and Postgres refuses to store it, so the request failed with a 500.
    given()
        .contentType(ContentType.JSON)
        .body(json("Hall\\u0000Two", city, 100))
        .when()
        .post("/venues")
        .then()
        .statusCode(400)
        .body("detail", containsString("name can't contain control characters"));
    given()
        .contentType(ContentType.JSON)
        .body(json("Hall", "Pro\\u0007vo", 100))
        .when()
        .post("/venues")
        .then()
        .statusCode(400)
        .body("detail", containsString("city can't contain control characters"));
  }

  /** A request sent exactly as given: REST Assured would add a multipart boundary itself. */
  private int rawStatus(String method, String path, String contentType, String body) throws Exception {
    var request =
        java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + path))
            .header("Content-Type", contentType)
            .method(method, java.net.http.HttpRequest.BodyPublishers.ofString(body))
            .build();
    try (var http = java.net.http.HttpClient.newHttpClient()) {
      return http.send(request, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode();
    }
  }

  @Test
  void aMultipartRequestIsUnsupportedNotA500() throws Exception {
    // Found by Schemathesis (Dec 2026): Spring tried to read any multipart/form-data request
    // as an upload, and one with no boundary failed with a 500 on every endpoint. The API
    // takes no uploads: a body it can't read is 415, and a GET ignores the header.
    long id = create("Hall", 100);
    assertThat(rawStatus("POST", "/venues", "multipart/form-data", json("Hall", city, 10)))
        .isEqualTo(415);
    assertThat(rawStatus("PUT", "/venues/" + id + "/capacity", "multipart/form-data", "{}"))
        .isEqualTo(415);
    assertThat(rawStatus("GET", "/venues/" + id, "multipart/form-data", "")).isEqualTo(200);
  }

  @Test
  void responsesTellBrowsersNotToSniffOrShareThem() {
    // Found by ZAP's API scan (Dec 2026): neither header was sent.
    long id = create("Hall", 100);
    for (var response :
        List.of(
            given().when().get("/venues/" + id),
            given().when().get("/venues/999999999"),
            given().urlEncodingEnabled(true).when().get("/venues?city=" + city))) {
      response.then().header("X-Content-Type-Options", "nosniff");
      response.then().header("Cross-Origin-Resource-Policy", "same-origin");
    }
  }

  @Test
  void aCitySearchWithANulFindsNothingInsteadOfFailing() {
    given()
        .urlEncodingEnabled(false)
        .when()
        .get("/venues?city=Provo%00")
        .then()
        .statusCode(200)
        .body("size()", equalTo(0));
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
  void simultaneousEditsFromTheSameVersionGiveOneWinnerAndStaleAnswersNever500()
      throws Exception {
    // Found in the Dec 2026 deep scan (B2). Edits that arrive together can all
    // pass the version check before any of them commits; JPA's @Version then
    // stops all but one, and that refusal must be a 412 like any stale edit.
    int editors = 8;
    ExecutorService pool = Executors.newFixedThreadPool(editors);
    try {
      for (int round = 0; round < 10; round++) {
        long id = create("Abravanel Hall " + round, 2_800);
        String etag = given().get("/venues/{id}", id).then().extract().header("ETag");
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> answers = new ArrayList<>();
        for (int i = 0; i < editors; i++) {
          int capacity = 2_000 + i;
          answers.add(
              pool.submit(
                  () -> {
                    go.await();
                    return given()
                        .contentType(ContentType.JSON)
                        .header("If-Match", etag)
                        .body("{\"capacity\":" + capacity + "}")
                        .when()
                        .put("/venues/{id}/capacity", id)
                        .then()
                        .extract()
                        .statusCode();
                  }));
        }
        go.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> answer : answers) {
          statuses.add(answer.get(30, TimeUnit.SECONDS));
        }
        assertThat(statuses).as("round %d: %s", round, statuses).containsOnly(200, 412);
        assertThat(statuses).as("round %d: %s", round, statuses).containsOnlyOnce(200);
      }
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void anEditThatKeepsTheSameCapacityStillMovesTheVersionOn() {
    // Found by the k6 contention test (Dec 2026). An edit that changed nothing left the
    // version where it was, so a second edit from the same version could also succeed.
    long id = create("Eccles Theater", 2_500);
    String before = given().get("/venues/{id}", id).then().extract().header("ETag");
    String after =
        given()
            .contentType(ContentType.JSON)
            .header("If-Match", before)
            .body("{\"capacity\":2500}")
            .when()
            .put("/venues/{id}/capacity", id)
            .then()
            .statusCode(200)
            .extract()
            .header("ETag");
    assertThat(after).as("ETag after a same-value edit").isNotEqualTo(before);
    given()
        .contentType(ContentType.JSON)
        .header("If-Match", before)
        .body("{\"capacity\":2600}")
        .when()
        .put("/venues/{id}/capacity", id)
        .then()
        .statusCode(412);
  }

  @Test
  void simultaneousEditsWhereSomeKeepTheCapacityStillGiveOneWinner() throws Exception {
    int editors = 8;
    ExecutorService pool = Executors.newFixedThreadPool(editors);
    try {
      for (int round = 0; round < 10; round++) {
        long id = create("Capitol Theatre " + round, 1_200);
        String etag = given().get("/venues/{id}", id).then().extract().header("ETag");
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> answers = new ArrayList<>();
        for (int i = 0; i < editors; i++) {
          int capacity = i % 2 == 0 ? 1_200 : 1_300 + i; // half send the capacity it already has
          answers.add(
              pool.submit(
                  () -> {
                    go.await();
                    return given()
                        .contentType(ContentType.JSON)
                        .header("If-Match", etag)
                        .body("{\"capacity\":" + capacity + "}")
                        .when()
                        .put("/venues/{id}/capacity", id)
                        .then()
                        .extract()
                        .statusCode();
                  }));
        }
        go.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> answer : answers) {
          statuses.add(answer.get(30, TimeUnit.SECONDS));
        }
        assertThat(statuses).as("round %d: %s", round, statuses).containsOnly(200, 412);
        assertThat(statuses).as("round %d: %s", round, statuses).containsOnlyOnce(200);
      }
    } finally {
      pool.shutdownNow();
    }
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
