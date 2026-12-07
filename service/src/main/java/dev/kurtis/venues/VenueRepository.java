package dev.kurtis.venues;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VenueRepository extends JpaRepository<Venue, Long> {

  List<Venue> findByCityIgnoreCaseOrderByName(String city);

  /** Used only by the planted city-case bug. */
  List<Venue> findByCityOrderByName(String city);

  List<Venue> findAllByOrderByName();

  /**
   * Sets the capacity and moves the version on, only if the version is still the one the
   * client saw, in one statement. Returns the rows changed: 0 means stale (or unknown).
   * The version moves on even when the capacity is unchanged, so two edits from the same
   * version can never both succeed.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update Venue v set v.capacity = :capacity, v.version = v.version + 1"
          + " where v.id = :id and v.version = :expected")
  int changeCapacityIfVersion(
      @Param("id") long id, @Param("capacity") int capacity, @Param("expected") long expected);
}
