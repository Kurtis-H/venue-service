package dev.kurtis.venues;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "venues")
public class Venue {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, length = VenueRules.MAX_NAME)
  private String name;

  @Column(nullable = false, length = VenueRules.MAX_CITY)
  private String city;

  @Column(nullable = false)
  private int capacity;

  /** Optimistic lock: bumped on every update, and sent to clients as the ETag. */
  @Version
  @Column(nullable = false)
  private long version;

  protected Venue() {}

  public Venue(String name, String city, int capacity) {
    this.name = name;
    this.city = city;
    this.capacity = capacity;
  }

  public Long getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public String getCity() {
    return city;
  }

  public int getCapacity() {
    return capacity;
  }

  public void setCapacity(int capacity) {
    this.capacity = capacity;
  }

  public long getVersion() {
    return version;
  }
}
