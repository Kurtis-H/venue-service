package dev.kurtis.venues;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Venues for the booking platform: where events happen, and how many people each holds. */
@SpringBootApplication
public class VenueServiceApplication {

  public static void main(String[] args) {
    SpringApplication.run(VenueServiceApplication.class, args);
  }
}
