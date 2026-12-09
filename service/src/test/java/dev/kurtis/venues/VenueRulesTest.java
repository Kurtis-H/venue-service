package dev.kurtis.venues;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The validation boundaries, tested on both sides of each edge. */
class VenueRulesTest {

  @ParameterizedTest
  @ValueSource(ints = {1, 2, 99_999, 100_000})
  void capacitiesInsideTheRangeAreValid(int capacity) {
    assertThat(VenueRules.problem("Hall", "Provo", capacity)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(ints = {Integer.MIN_VALUE, -1, 0, 100_001, Integer.MAX_VALUE})
  void capacitiesOutsideTheRangeAreRejected(int capacity) {
    assertThat(VenueRules.problem("Hall", "Provo", capacity)).hasValueSatisfying(
        problem -> assertThat(problem).startsWith("capacity must be between 1 and 100000"));
  }

  @Test
  void aMissingCapacityIsRejected() {
    assertThat(VenueRules.problem("Hall", "Provo", null)).contains("capacity is required");
  }

  @ParameterizedTest
  @CsvSource(
      nullValues = "NULL",
      value = {"NULL, name is required", "'', name is required", "'   ', name is required"})
  void aBlankNameIsRejected(String name, String expected) {
    assertThat(VenueRules.problem(name, "Provo", 100)).contains(expected);
  }

  @Test
  void aNameIsLimitedTo120Characters() {
    assertThat(VenueRules.problem("x".repeat(120), "Provo", 100)).isEmpty();
    assertThat(VenueRules.problem("x".repeat(121), "Provo", 100))
        .contains("name must be at most 120 characters");
  }

  @Test
  void surroundingSpacesDontCountTowardTheLimit() {
    assertThat(VenueRules.problem("  " + "x".repeat(120) + "  ", "Provo", 100)).isEmpty();
  }

  @Test
  void aCityIsRequiredAndLimitedTo80Characters() {
    assertThat(VenueRules.problem("Hall", " ", 100)).contains("city is required");
    // The boundary itself: without this, ">" could become ">=" and nothing would fail
    // (a surviving PIT mutant).
    assertThat(VenueRules.problem("Hall", "y".repeat(80), 100)).isEmpty();
    assertThat(VenueRules.problem("Hall", "y".repeat(81), 100))
        .contains("city must be at most 80 characters");
  }

  @Test
  void theFirstProblemIsReported() {
    assertThat(VenueRules.problem("", "", 0)).contains("name is required");
  }

  @ParameterizedTest
  @CsvSource({"3, 3", "'\"3\"', 3", "'W/\"3\"', 3", "' \"7\" ', 7", "abc, -1", "'\"\"', -1"})
  void ifMatchAcceptsQuotedAndWeakTags(String ifMatch, long expected) {
    assertThat(VenueApi.version(ifMatch)).isEqualTo(expected);
  }
}
