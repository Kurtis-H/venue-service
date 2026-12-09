package dev.kurtis.venues.ui;

import static org.testng.Assert.assertTrue;

import com.deque.html.axecore.results.Results;
import com.deque.html.axecore.selenium.AxeBuilder;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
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
 * axe-core's WCAG 2.0, 2.1 and 2.2 A and AA rules against the admin page in a real Chrome, in
 * each state an admin sees: the list, and a refused add with its error.
 */
public class AdminPageAccessibilityTest {

  private static final List<String> WCAG =
      List.of("wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa");

  private final String base = System.getProperty("base.url", "http://localhost:8080");
  private final String run = UUID.randomUUID().toString().substring(0, 8);
  private WebDriver driver;
  private WebDriverWait wait;

  @BeforeClass
  public void startBrowser() {
    ChromeOptions options = new ChromeOptions();
    options.addArguments("--headless=new", "--window-size=1280,900", "--disable-dev-shm-usage");
    driver = new ChromeDriver(options);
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
    wait.until(ExpectedConditions.stalenessOf(form));
  }

  private void assertNoViolations() {
    Results results = new AxeBuilder().withTags(WCAG).analyze(driver);
    String problems =
        results.getViolations().stream()
            .flatMap(
                rule ->
                    rule.getNodes().stream()
                        .limit(3)
                        .map(
                            node ->
                                rule.getId()
                                    + " ("
                                    + rule.getImpact()
                                    + "): "
                                    + rule.getHelp()
                                    + " at "
                                    + node.getTarget()))
            .collect(Collectors.joining("\n"));
    assertTrue(problems.isEmpty(), problems);
  }

  @Test
  public void theListOfVenues() {
    add("Hall " + run, "Axe City " + run, "300");
    assertNoViolations();
  }

  @Test
  public void aRefusedAddWithItsError() {
    add("Empty " + run, "Axe City " + run, "0");
    assertTrue(driver.findElement(By.id("error")).isDisplayed());
    assertNoViolations();
  }
}
