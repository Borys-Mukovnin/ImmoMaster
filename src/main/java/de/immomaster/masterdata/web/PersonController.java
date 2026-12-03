package de.immomaster.masterdata.web;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.masterdata.PersonData;
import de.immomaster.masterdata.PersonDetails;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.masterdata.internal.PersonListColumn;
import de.immomaster.masterdata.internal.PersonListRow;
import de.immomaster.masterdata.internal.PersonListService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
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

/**
 * Person pages (F-04, UC-03): list, form and detail page. ADMIN and CLERK edit; MANAGEMENT reads
 * and gets the IBAN masked by the service (3.3.1, T-26).
 */
@Controller
class PersonController {

  private static final String LIST_VIEW = "masterdata/persons";
  private static final String PERSON_VIEW = "masterdata/person";
  private static final String LIST = "redirect:/persons";
  private static final String EDIT_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final String NOT_FOUND = "Die Person wurde nicht gefunden.";
  private static final String CHECK_INPUT = "Bitte die markierten Eingaben prüfen.";

  /** Far beyond any real page; larger offsets are rejected by the database layer. */
  private static final int MAX_PAGE = 1_000_000;

  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private final PersonService persons;
  private final PersonListService list;
  private final Validator validator;

  PersonController(PersonService persons, PersonListService list, Validator validator) {
    this.persons = persons;
    this.list = list;
    this.validator = validator;
  }

  /** A column heading with its sort link. */
  record Column(String label, String sort, String dir, String aria, String mark) {}

  /** The list; anonymized persons only on request. */
  @GetMapping("/persons")
  String list(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "false") boolean anonymized,
      @RequestParam(required = false) String sort,
      @RequestParam(required = false) String dir,
      @RequestParam(defaultValue = "0") int page,
      Model model) {
    PersonListColumn column = PersonListColumn.parse(sort);
    boolean ascending = !"desc".equals(dir);
    int chosenPage = Math.clamp(page, 0, MAX_PAGE);
    Page<PersonListRow> result = list.list(q, anonymized, column, ascending, chosenPage);
    model.addAttribute("q", q);
    model.addAttribute("anonymized", anonymized);
    model.addAttribute("sort", column.param());
    model.addAttribute("dir", ascending ? "asc" : "desc");
    model.addAttribute("columns", columns(column, ascending));
    model.addAttribute("rows", result.getContent());
    model.addAttribute("page", chosenPage);
    model.addAttribute("pageSize", PersonListService.PAGE_SIZE);
    model.addAttribute("total", result.getTotalElements());
    return LIST_VIEW;
  }

  /** Empty form. */
  @GetMapping("/persons/new")
  @PreAuthorize(EDIT_ROLES)
  String newPerson(Model model) {
    return render(model, null, new PersonForm(), true);
  }

  /** Creates a person and opens the detail page. */
  @PostMapping("/persons")
  @PreAuthorize(EDIT_ROLES)
  String create(
      @ModelAttribute("form") PersonForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    PersonData data = form.toData(validator, binding);
    if (binding.hasErrors()) {
      model.addAttribute("error", CHECK_INPUT);
      return render(model, null, form, true);
    }
    long id;
    try {
      id = persons.create(data);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, null, form, true);
    }
    redirect.addFlashAttribute("success", "Person angelegt.");
    return redirectTo(id);
  }

  /** Detail page: the form for ADMIN and CLERK, otherwise and for anonymized persons read-only. */
  @GetMapping("/persons/{id}")
  String show(
      @PathVariable long id, HttpServletRequest request, Model model, RedirectAttributes redirect) {
    Optional<PersonDetails> person = persons.findDetails(id);
    if (person.isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    boolean mayEdit = request.isUserInRole("ADMIN") || request.isUserInRole("CLERK");
    return render(model, person.get(), PersonForm.of(person.get()), mayEdit);
  }

  /** Changes a person. */
  @PostMapping("/persons/{id}")
  @PreAuthorize(EDIT_ROLES)
  String update(
      @PathVariable long id,
      @ModelAttribute("form") PersonForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    Optional<PersonDetails> person = persons.findDetails(id);
    if (person.isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    PersonData data = form.toData(validator, binding);
    if (binding.hasErrors() || form.getVersion() == null) {
      model.addAttribute("error", CHECK_INPUT);
      return render(model, person.get(), form, true);
    }
    try {
      persons.update(id, data, form.getVersion());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, person.get(), form, true);
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("reload", true);
      return render(model, person.get(), form, true);
    }
    redirect.addFlashAttribute("success", "Person gespeichert.");
    return redirectTo(id);
  }

  /** Deletes a person who is not a party of a lease (BR-10). */
  @PostMapping("/persons/{id}/delete")
  @PreAuthorize(EDIT_ROLES)
  String delete(@PathVariable long id, @RequestParam long version, RedirectAttributes redirect) {
    if (persons.findById(id).isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    try {
      persons.delete(id, version);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
      return redirectTo(id);
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      return redirectTo(id);
    }
    redirect.addFlashAttribute("success", "Person gelöscht.");
    return LIST;
  }

  /** {@code person} is the stored state, or null for a new person; {@code form} what is shown. */
  private String render(Model model, PersonDetails person, PersonForm form, boolean mayEdit) {
    model.addAttribute("form", form);
    model.addAttribute("person", person);
    model.addAttribute("editable", mayEdit && (person == null || person.anonymizedOn() == null));
    if (person == null) {
      model.addAttribute("heading", "Neue Person");
      return PERSON_VIEW;
    }
    PersonSummary summary = persons.findById(person.id()).orElseThrow();
    model.addAttribute("heading", summary.displayName());
    model.addAttribute("dateFormat", GERMAN_DATE);
    if (person.anonymizedOn() == null) {
      model.addAttribute("letter", persons.letterRecipient(List.of(person.id())));
    }
    return PERSON_VIEW;
  }

  /** The active column gets the link to the opposite direction. */
  private static List<Column> columns(PersonListColumn active, boolean ascending) {
    return Arrays.stream(PersonListColumn.values())
        .map(c -> {
          if (c != active) {
            return new Column(c.label(), c.param(), "asc", null, "");
          }
          return ascending
              ? new Column(c.label(), c.param(), "desc", "ascending", " ▲")
              : new Column(c.label(), c.param(), "asc", "descending", " ▼");
        })
        .toList();
  }

  private static String redirectTo(long id) {
    return "redirect:/persons/" + id;
  }
}
