package dev.kurtis.venues.ui;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

/**
 * The admin page in a real Chrome, with Selenium WebDriver and TestNG. Runs against a started
 * service (-Dbase.url). Names are unique per run, so reruns against the same database still
 * test what they mean to.
 */
public class AdminPageTest {

  private final String base = System.getProperty("base.url", "http://localhost:8080");
  private final String run = UUID.randomUUID().toString().substring(0, 8);
  private WebDriver driver;
  private WebDriverWait wait;

  @BeforeClass
  public void startBrowser() {
    ChromeOptions options = new ChromeOptions();
    options.addArguments("--headless=new", "--window-size=1280,900", "--disable-dev-shm-usage");
    driver = new ChromeDriver(options); // Selenium Manager finds Chrome and a matching driver
    wait = new WebDriverWait(driver, Duration.ofSeconds(10));
  }

  @AfterClass(alwaysRun = true)
  public void stopBrowser() {
    if (driver != null) {
      driver.quit();
    }
  }

  private void add(String name, String city, String capacity) {
    driver.get(base + "/admin/venues");
    WebElement form = driver.findElement(By.tagName("form"));
    driver.findElement(By.id("name")).sendKeys(name);
    driver.findElement(By.id("city")).sendKeys(city);
    driver.findElement(By.id("capacity")).sendKeys(capacity);
    driver.findElement(By.id("add")).click();
    wait.until(ExpectedConditions.stalenessOf(form)); // the page reloaded with the result
  }

  /** The table rows whose city cell is exactly this city. */
  private List<WebElement> rowsIn(String city) {
    return driver.findElements(By.cssSelector("#venues tbody tr")).stream()
        .filter(row -> row.findElement(By.className("city")).getText().equals(city))
        .toList();
  }

  @Test
  public void anAddedVenueAppearsInTheList() {
    String city = "Ogden " + run;
    add("Peery's Egyptian Theater", city, "850");

    List<WebElement> rows = rowsIn(city);
    assertEquals(rows.size(), 1, "one new row for " + city);
    assertEquals(rows.get(0).findElement(By.className("name")).getText(), "Peery's Egyptian Theater");
    assertEquals(rows.get(0).findElement(By.className("capacity")).getText(), "850");
    assertTrue(driver.findElements(By.id("error")).isEmpty(), "no error shown");
  }

  @Test
  public void zeroCapacityShowsAnErrorAndAddsNothing() {
    String city = "Logan " + run;
    add("Empty Hall", city, "0");

    WebElement error = driver.findElement(By.id("error"));
    assertTrue(error.getText().startsWith("capacity must be between 1 and 100000"), error.getText());
    assertEquals(error.getAttribute("role"), "alert", "announced to screen readers");
    assertEquals(driver.findElement(By.id("name")).getAttribute("value"), "Empty Hall", "kept");
    assertTrue(rowsIn(city).isEmpty(), "nothing added");
  }

  @Test
  public void aNameIsShownAsTextNotRunAsHtml() {
    String city = "Moab " + run;
    String marker = "injected-" + run;
    String name = "<img id=\"" + marker + "\" src=\"x\">Arches Hall";
    add(name, city, "300");

    assertTrue(driver.findElements(By.id(marker)).isEmpty(), "the name's markup became an element");
    List<WebElement> rows = rowsIn(city);
    assertEquals(rows.size(), 1);
    assertEquals(rows.get(0).findElement(By.className("name")).getText(), name, "shown literally");
  }
}
