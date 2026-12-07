package dev.kurtis.venues;

import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The JSON API. Each venue carries its version as an ETag; changing it needs If-Match with that
 * ETag, so a client working from a stale copy gets 412 instead of overwriting newer data.
 */
@RestController
@RequestMapping("/venues")
public class VenueApi {

  public record VenueRequest(String name, String city, Integer capacity) {}

  public record CapacityRequest(Integer capacity) {}

  public record VenueResponse(long id, String name, String city, int capacity) {
    static VenueResponse of(Venue venue) {
      return new VenueResponse(venue.getId(), venue.getName(), venue.getCity(), venue.getCapacity());
    }
  }

  private final VenueService service;

  public VenueApi(VenueService service) {
    this.service = service;
  }

  @PostMapping
  public ResponseEntity<VenueResponse> create(@RequestBody VenueRequest request) {
    Venue venue = service.create(request.name(), request.city(), request.capacity());
    return ResponseEntity.created(URI.create("/venues/" + venue.getId()))
        .eTag(String.valueOf(venue.getVersion()))
        .body(VenueResponse.of(venue));
  }

  @GetMapping("/{id}")
  public ResponseEntity<VenueResponse> get(@PathVariable long id) {
    Venue venue = service.get(id);
    return ResponseEntity.ok().eTag(String.valueOf(venue.getVersion())).body(VenueResponse.of(venue));
  }

  @GetMapping
  public List<VenueResponse> inCity(@RequestParam String city) {
    return service.inCity(city).stream().map(VenueResponse::of).toList();
  }

  @PutMapping("/{id}/capacity")
  public ResponseEntity<VenueResponse> changeCapacity(
      @PathVariable long id,
      @RequestHeader(name = "If-Match", required = false) String ifMatch,
      @RequestBody CapacityRequest request) {
    if (ifMatch == null || ifMatch.isBlank()) {
      ProblemDetail problem =
          ProblemDetail.forStatusAndDetail(
              HttpStatus.PRECONDITION_REQUIRED,
              "send If-Match with the venue's ETag, so a stale copy can't overwrite newer data");
      return ResponseEntity.of(problem).build();
    }
    Venue venue = service.changeCapacity(id, request.capacity(), version(ifMatch));
    return ResponseEntity.ok().eTag(String.valueOf(venue.getVersion())).body(VenueResponse.of(venue));
  }

  /** "3", "\"3\"" or W/"3" all mean version 3. Anything else can't match: -1. */
  static long version(String ifMatch) {
    String tag = ifMatch.strip();
    if (tag.startsWith("W/")) {
      tag = tag.substring(2);
    }
    tag = tag.replace("\"", "");
    try {
      return Long.parseLong(tag);
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  @ExceptionHandler(VenueErrors.Invalid.class)
  ProblemDetail invalid(VenueErrors.Invalid e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
  }

  @ExceptionHandler(VenueErrors.NotFound.class)
  ProblemDetail notFound(VenueErrors.NotFound e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
  }

  @ExceptionHandler(VenueErrors.Stale.class)
  ProblemDetail stale(VenueErrors.Stale e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.PRECONDITION_FAILED, e.getMessage());
  }

  /**
   * Edits that arrive together can all pass the version check before any commits; JPA's
   * {@code @Version} then refuses all but the first. That refusal is the same stale edit, so it
   * gets the same 412, not a 500 (found in the Dec 2026 deep scan).
   */
  @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
  ProblemDetail collided(ObjectOptimisticLockingFailureException e) {
    return ProblemDetail.forStatusAndDetail(
        HttpStatus.PRECONDITION_FAILED,
        "someone else changed this venue at the same moment; get it again and retry");
  }
}
