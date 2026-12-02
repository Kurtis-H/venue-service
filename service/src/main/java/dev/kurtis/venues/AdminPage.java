package dev.kurtis.venues;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** A small server-rendered admin page, for the Selenium suite to test. */
@Controller
@RequestMapping("/admin/venues")
public class AdminPage {

  private final VenueService service;
  private final Bugs bugs;

  public AdminPage(VenueService service, Bugs bugs) {
    this.service = service;
    this.bugs = bugs;
  }

  @GetMapping
  public String list(Model model) {
    model.addAttribute("venues", service.all());
    model.addAttribute("unescaped", bugs.on(Bugs.UNESCAPED_NAME));
    return "venues";
  }

  @PostMapping
  public String add(
      @RequestParam String name,
      @RequestParam String city,
      @RequestParam String capacity,
      Model model) {
    try {
      service.create(name, city, parse(capacity));
      return "redirect:/admin/venues";
    } catch (VenueErrors.Invalid e) {
      model.addAttribute("error", e.getMessage());
      model.addAttribute("name", name);
      model.addAttribute("city", city);
      model.addAttribute("capacity", capacity);
      return list(model);
    }
  }

  private static Integer parse(String capacity) {
    try {
      return Integer.valueOf(capacity.strip());
    } catch (NumberFormatException e) {
      throw new VenueErrors.Invalid("capacity must be a whole number");
    }
  }
}
