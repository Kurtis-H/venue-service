package dev.kurtis.venues;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VenueRepository extends JpaRepository<Venue, Long> {

  List<Venue> findByCityIgnoreCaseOrderByName(String city);

  /** Used only by the planted city-case bug. */
  List<Venue> findByCityOrderByName(String city);

  List<Venue> findAllByOrderByName();
}
