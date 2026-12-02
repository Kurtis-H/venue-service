package dev.kurtis.venues;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Planted bugs, switched on with app.bugs (or APP_BUGS) as a comma-separated list. Each one is
 * a mistake real services make, and CI proves a specific test catches each (scripts/prove-bugs.sh).
 */
@Component
public class Bugs {

  /** A capacity of 0 is accepted: the lower bound is off by one. */
  public static final String ZERO_CAPACITY = "zero-capacity";

  /** Searching by city is case-sensitive, so "salt lake city" misses "Salt Lake City". */
  public static final String CITY_CASE = "city-case";

  /** If-Match is ignored, so a stale update silently overwrites a newer one. */
  public static final String LOST_UPDATE = "lost-update";

  /** An unknown venue id dereferences null and answers 500 instead of 404. */
  public static final String MISSING_404 = "missing-404";

  /** The admin page renders venue names as HTML, so a name can inject markup (stored XSS). */
  public static final String UNESCAPED_NAME = "unescaped-name";

  public static final Set<String> KNOWN =
      Set.of(ZERO_CAPACITY, CITY_CASE, LOST_UPDATE, MISSING_404, UNESCAPED_NAME);

  private final Set<String> on;

  public Bugs(@Value("${app.bugs:}") String bugs) {
    on =
        Arrays.stream(bugs.split(","))
            .map(String::trim)
            .filter(name -> !name.isEmpty())
            .collect(Collectors.toUnmodifiableSet());
    for (String name : on) {
      if (!KNOWN.contains(name)) {
        throw new IllegalArgumentException("Unknown bug '" + name + "'. Known: " + KNOWN);
      }
    }
  }

  public boolean on(String name) {
    return on.contains(name);
  }
}
