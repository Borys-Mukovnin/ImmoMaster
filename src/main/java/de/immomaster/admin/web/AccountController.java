package de.immomaster.admin.web;

import de.immomaster.admin.internal.user.PasswordPolicy;
import de.immomaster.admin.internal.user.UserManagementService;
import de.immomaster.common.error.BusinessException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Own password change for every logged-in user (F-80). Outside {@code /admin/**}, which is ADMIN
 * only.
 */
@Controller
class AccountController {

  static final String VIEW = "admin/account-password";
  private static final String PATH = "/account/password";

  private final UserManagementService users;

  AccountController(UserManagementService users) {
    this.users = users;
  }

  /** Shows the password form. */
  @GetMapping(PATH)
  String form(Model model) {
    model.addAttribute("minPasswordLength", PasswordPolicy.MIN_LENGTH);
    return VIEW;
  }

  /** Changes the own password after checking the current one. */
  @PostMapping(PATH)
  String change(
      @RequestParam(required = false) String currentPassword,
      @RequestParam(required = false) String newPassword,
      @RequestParam(required = false) String confirmPassword,
      Model model,
      RedirectAttributes redirect) {
    model.addAttribute("minPasswordLength", PasswordPolicy.MIN_LENGTH);
    String violation = PasswordPolicy.violation(newPassword);
    if (violation != null) {
      model.addAttribute("error", violation);
      return VIEW;
    }
    if (!newPassword.equals(confirmPassword)) {
      model.addAttribute("error", "Die Wiederholung stimmt nicht mit dem neuen Passwort überein.");
      return VIEW;
    }
    try {
      users.changeOwnPassword(currentPassword, newPassword);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return VIEW;
    }
    redirect.addFlashAttribute("success", "Ihr Passwort wurde geändert.");
    return "redirect:" + PATH;
  }
}
