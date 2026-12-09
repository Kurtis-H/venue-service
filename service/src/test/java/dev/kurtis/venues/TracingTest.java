package dev.kurtis.venues;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.restassured.RestAssured;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * A request from another service carries its trace in a W3C traceparent header. The venue
 * service must continue that trace, so one booking can be followed across both services.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfig.class, TracingTest.Spans.class})
class TracingTest {

  @TestConfiguration(proxyBeanMethods = false)
  static class Spans {
    @Bean
    InMemorySpanExporter spans() {
      return InMemorySpanExporter.create();
    }
  }

  private static final String TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String CALLER_SPAN = "00f067aa0ba902b7";

  @Autowired InMemorySpanExporter spans;

  @Value("${local.server.port}")
  int port;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
    spans.reset();
  }

  /** Spans are exported in batches, a few seconds apart: retry the check for a while. */
  private static void eventually(Runnable check) throws InterruptedException {
    long until = System.nanoTime() + Duration.ofSeconds(20).toNanos();
    while (true) {
      try {
        check.run();
        return;
      } catch (AssertionError e) {
        if (System.nanoTime() > until) {
          throw e;
        }
        Thread.sleep(250);
      }
    }
  }

  private SpanData serverSpan() {
    List<SpanData> found =
        spans.getFinishedSpanItems().stream()
            .filter(s -> s.getKind() == SpanKind.SERVER && s.getTraceId().equals(TRACE))
            .toList();
    assertThat(found).as("server spans in the caller's trace").hasSize(1);
    return found.get(0);
  }

  @Test
  void aCallersTraceIsContinued() throws InterruptedException {
    given()
        .header("traceparent", "00-" + TRACE + "-" + CALLER_SPAN + "-01")
        .when()
        .get("/venues?city=Nowhere")
        .then()
        .statusCode(200);
    eventually(() -> assertThat(serverSpan().getParentSpanId()).isEqualTo(CALLER_SPAN));
  }

  @Test
  void aRequestWithoutOneStartsItsOwnTrace() throws InterruptedException {
    given().when().get("/venues?city=Nowhere").then().statusCode(200);
    eventually(
        () ->
            assertThat(spans.getFinishedSpanItems())
                .anySatisfy(
                    s -> {
                      assertThat(s.getKind()).isEqualTo(SpanKind.SERVER);
                      assertThat(s.getParentSpanContext().isValid()).isFalse();
                    }));
  }
}
