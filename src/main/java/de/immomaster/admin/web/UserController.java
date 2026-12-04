package de.immomaster.admin.web;

import de.immomaster.admin.internal.user.PasswordPolicy;
import de.immomaster.admin.internal.user.UserAccount;
import de.immomaster.admin.internal.user.UserManagementService;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.common.security.Role;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** User management pages (F-80, UC-14), ADMIN only. The service enforces the same rule. */
@Controller
@PreAuthorize("hasRole('ADMIN')")
class UserController {

  static final String LIST_VIEW = "admin/users";
  static final String FORM_VIEW = "admin/user";
  private static final String LIST = "redirect:/admin/users";
  private static final String NOT_FOUND = "Das Benutzerkonto wurde nicht gefunden.";
  private static final String UNREADABLE = "Die Eingaben konnten nicht gelesen werden.";

  private final UserManagementService users;

  UserController(UserManagementService users) {
    this.users = users;
  }

  /** Lists all accounts with role and status. */
  @GetMapping("/admin/users")
  String list(Model model) {
    model.addAttribute("users", users.findAll());
    return LIST_VIEW;
  }

  /** Shows the form for a new account. */
  @GetMapping("/admin/users/new")
  String newForm(Model model) {
    UserForm form = new UserForm();
    form.setRole(Role.CLERK);
    return renderForm(model, form, null);
  }

  /** Creates an account. */
  @PostMapping("/admin/users")
  String create(
      @ModelAttribute("form") UserForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    if (binding.hasErrors()) {
      model.addAttribute("error", UNREADABLE);
      return renderForm(model, form, null);
    }
    try {
      long id = users.create(form.getLogin(), form.getName(), form.getRole(), form.getPassword());
      redirect.addFlashAttribute(
          "success", "Benutzerkonto „" + form.getLogin().strip() + "“ angelegt.");
      return "redirect:/admin/users/" + id;
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      form.setPassword(null);
      return renderForm(model, form, null);
    }
  }

  /** Shows an account with its edit form and actions. */
  @GetMapping("/admin/users/{id}")
  String edit(@PathVariable long id, Model model, RedirectAttributes redirect) {
    UserAccount account = users.findById(id).orElse(null);
    if (account == null) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    UserForm form = new UserForm();
    form.setLogin(account.login());
    form.setName(account.displayName());
    form.setRole(account.role());
    form.setVersion(account.version());
    return renderForm(model, form, account);
  }

  /** Changes name and role. */
  @PostMapping("/admin/users/{id}")
  String update(
      @PathVariable long id,
      @ModelAttribute("form") UserForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    UserAccount account = users.findById(id).orElse(null);
    if (account == null) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    form.setLogin(account.login());
    if (binding.hasErrors() || form.getVersion() == null) {
      model.addAttribute("error", UNREADABLE);
      return renderForm(model, form, account);
    }
    try {
      users.update(id, form.getName(), form.getRole(), form.getVersion());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return renderForm(model, form, account);
    } catch (OptimisticLockingFailureException e) {
      return stale(model, form, account);
    }
    redirect.addFlashAttribute("success", "Benutzerkonto „" + account.login() + "“ gespeichert.");
    return "redirect:/admin/users/" + id;
  }

  /** Sets a new password. */
  @PostMapping("/admin/users/{id}/password")
  String setPassword(
      @PathVariable long id,
      @RequestParam(required = false) String password,
      @RequestParam(required = false) Long version,
      RedirectAttributes redirect) {
    return action(
        id, version, redirect, "Neues Passwort gesetzt.", v -> users.setPassword(id, password, v));
  }

  /** Unlocks a locked account. */
  @PostMapping("/admin/users/{id}/unlock")
  String unlock(
      @PathVariable long id,
      @RequestParam(required = false) Long version,
      RedirectAttributes redirect) {
    return action(id, version, redirect, "Konto entsperrt.", v -> users.unlock(id, v));
  }

  /** Deactivates an account. */
  @PostMapping("/admin/users/{id}/deactivate")
  String deactivate(
      @PathVariable long id,
      @RequestParam(required = false) Long version,
      RedirectAttributes redirect) {
    return action(
        id,
        version,
        redirect,
        "Konto deaktiviert. Es wird 12 Monate nach der Deaktivierung gelöscht.",
        v -> users.deactivate(id, v));
  }

  /** Reactivates a deactivated account. */
  @PostMapping("/admin/users/{id}/reactivate")
  String reactivate(
      @PathVariable long id,
      @RequestParam(required = false) Long version,
      RedirectAttributes redirect) {
    return action(id, version, redirect, "Konto wieder aktiviert.", v -> users.reactivate(id, v));
  }

  /** Runs a one-click action and shows its result on the account page. */
  private String action(
      long id, Long version, RedirectAttributes redirect, String success, VersionedAction action) {
    String target = "redirect:/admin/users/" + id;
    if (users.findById(id).isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    if (version == null) {
      redirect.addFlashAttribute("error", UNREADABLE);
      return target;
    }
    try {
      action.run(version);
      redirect.addFlashAttribute("success", success);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    } catch (OptimisticLockingFailureException e) {
      // the account page shows the current state, so reloading is the redirect itself
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    }
    return target;
  }

  private String stale(Model model, UserForm form, UserAccount account) {
    model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    model.addAttribute("reloadId", account.id());
    return renderForm(model, form, account);
  }

  private String renderForm(Model model, UserForm form, UserAccount account) {
    model.addAttribute("form", form);
    model.addAttribute("account", account);
    model.addAttribute("roles", Role.values());
    model.addAttribute("minPasswordLength", PasswordPolicy.MIN_LENGTH);
    return FORM_VIEW;
  }

  @FunctionalInterface
  private interface VersionedAction {
    void run(long version);
  }

  /** Form-backing object for creating and editing an account. */
  public static class UserForm {

    private String login;
    private String name;
    private Role role;
    private String password;
    private Long version;

    public String getLogin() {
      return login;
    }

    public void setLogin(String login) {
      this.login = login;
    }

    public String getName() {
      return name;
    }

    public void setName(String name) {
      this.name = name;
    }

    public Role getRole() {
      return role;
    }

    public void setRole(Role role) {
      this.role = role;
    }

    public String getPassword() {
      return password;
    }

    public void setPassword(String password) {
      this.password = password;
    }

    public Long getVersion() {
      return version;
    }

    public void setVersion(Long version) {
      this.version = version;
    }
  }
}
