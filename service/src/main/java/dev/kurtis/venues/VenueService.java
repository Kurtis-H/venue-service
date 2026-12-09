package dev.kurtis.venues;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VenueService {

  private final VenueRepository venues;
  private final Bugs bugs;

  public VenueService(VenueRepository venues, Bugs bugs) {
    this.venues = venues;
    this.bugs = bugs;
  }

  @Transactional
  public Venue create(String name, String city, Integer capacity) {
    VenueRules.problem(name, city, capacity, minCapacity())
        .ifPresent(
            problem -> {
              throw new VenueErrors.Invalid(problem);
            });
    return venues.save(new Venue(name.strip(), city.strip(), capacity));
  }

  /** The planted zero-capacity bug is an off-by-one in the lower bound. */
  private int minCapacity() {
    return bugs.on(Bugs.ZERO_CAPACITY) ? 0 : VenueRules.MIN_CAPACITY;
  }

  @Transactional(readOnly = true)
  public Venue get(long id) {
    if (bugs.on(Bugs.MISSING_404)) {
      Venue venue = venues.findById(id).orElse(null);
      venue.getId(); // NullPointerException for an unknown id: a 500 instead of a 404
      return venue;
    }
    return venues.findById(id).orElseThrow(() -> new VenueErrors.NotFound(id));
  }

  @Transactional(readOnly = true)
  public List<Venue> inCity(String city) {
    if (VenueRules.hasControlCharacter(city)) {
      return List.of(); // no venue can be in a city like that, and Postgres won't compare a NUL
    }
    return bugs.on(Bugs.CITY_CASE)
        ? venues.findByCityOrderByName(city.strip())
        : venues.findByCityIgnoreCaseOrderByName(city.strip());
  }

  @Transactional(readOnly = true)
  public List<Venue> all() {
    return venues.findAllByOrderByName();
  }

  /**
   * Changes the capacity only if the client saw the latest version. Without this check, two
   * people editing the same venue silently overwrite each other (a lost update).
   *
   * <p>The check and the write are one conditional UPDATE that always moves the version on.
   * Found by the k6 contention test (Dec 2026): checking in Java and leaving the version to
   * JPA let an edit that set the capacity it already had succeed alongside a real one from
   * the same version. JPA wrote nothing for it, so nothing conflicted, and its client was told
   * 200 with a capacity that had just been overwritten.
   */
  @Transactional
  public Venue changeCapacity(long id, Integer capacity, long expectedVersion) {
    VenueRules.capacityProblem(capacity, minCapacity())
        .ifPresent(
            problem -> {
              throw new VenueErrors.Invalid(problem);
            });
    if (bugs.on(Bugs.LOST_UPDATE)) {
      Venue venue = get(id);
      venue.setCapacity(capacity);
      return venues.saveAndFlush(venue);
    }
    int changed = venues.changeCapacityIfVersion(id, capacity, expectedVersion);
    Venue venue = get(id); // 404 for an unknown id
    if (changed == 0) {
      throw new VenueErrors.Stale(venue.getVersion(), expectedVersion);
    }
    return venue;
  }
}
