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
   */
  @Transactional
  public Venue changeCapacity(long id, Integer capacity, long expectedVersion) {
    VenueRules.capacityProblem(capacity, minCapacity())
        .ifPresent(
            problem -> {
              throw new VenueErrors.Invalid(problem);
            });
    Venue venue = get(id);
    if (!bugs.on(Bugs.LOST_UPDATE) && venue.getVersion() != expectedVersion) {
      throw new VenueErrors.Stale(venue.getVersion(), expectedVersion);
    }
    venue.setCapacity(capacity);
    return venues.saveAndFlush(venue); // flush, so the returned version is the new one
  }
}
