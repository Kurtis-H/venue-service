package dev.kurtis.venues;

import java.util.Optional;

/** What makes a venue valid. Plain Java, so the boundaries are unit-tested without Spring. */
public final class VenueRules {

  public static final int MAX_NAME = 120;
  public static final int MAX_CITY = 80;
  public static final int MIN_CAPACITY = 1;
  public static final int MAX_CAPACITY = 100_000;

  private VenueRules() {}

  /** The first problem with this venue, or empty if it's valid. */
  public static Optional<String> problem(String name, String city, Integer capacity) {
    return problem(name, city, capacity, MIN_CAPACITY);
  }

  /** As above, with the lowest allowed capacity as a parameter, so the planted bug can lower it. */
  static Optional<String> problem(String name, String city, Integer capacity, int minCapacity) {
    if (name == null || name.isBlank()) {
      return Optional.of("name is required");
    }
    if (name.strip().length() > MAX_NAME) {
      return Optional.of("name must be at most " + MAX_NAME + " characters");
    }
    if (hasControlCharacter(name)) {
      return Optional.of("name can't contain control characters");
    }
    if (city == null || city.isBlank()) {
      return Optional.of("city is required");
    }
    if (city.strip().length() > MAX_CITY) {
      return Optional.of("city must be at most " + MAX_CITY + " characters");
    }
    if (hasControlCharacter(city)) {
      return Optional.of("city can't contain control characters");
    }
    return capacityProblem(capacity, minCapacity);
  }

  /**
   * Control characters have no place in a name, and Postgres refuses to store a NUL: before
   * this check, one in a name was a 500 (found by the generated-input scan, Dec 2026).
   */
  public static boolean hasControlCharacter(String text) {
    return text.codePoints().anyMatch(Character::isISOControl);
  }

  /** The capacity's problem, if any. */
  public static Optional<String> capacityProblem(Integer capacity, int minimum) {
    if (capacity == null) {
      return Optional.of("capacity is required");
    }
    if (capacity < minimum || capacity > MAX_CAPACITY) {
      return Optional.of(
          "capacity must be between " + MIN_CAPACITY + " and " + MAX_CAPACITY + ", got " + capacity);
    }
    return Optional.empty();
  }
}
