package dev.kurtis.venues;

/** The ways a venue request can fail, each mapped to an HTTP status in VenueApi. */
public final class VenueErrors {

  private VenueErrors() {}

  /** 400: the request breaks a rule in VenueRules. */
  public static class Invalid extends RuntimeException {
    public Invalid(String message) {
      super(message);
    }
  }

  /** 404. */
  public static class NotFound extends RuntimeException {
    public NotFound(long id) {
      super("venue " + id + " not found");
    }
  }

  /** 412: the client's copy is stale; someone else changed the venue since it was read. */
  public static class Stale extends RuntimeException {
    public Stale(long current, long sent) {
      super("venue changed since it was read (version " + current + ", If-Match " + sent + ")");
    }
  }
}
