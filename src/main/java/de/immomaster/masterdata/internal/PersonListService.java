package de.immomaster.masterdata.internal;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The person list of the browser pages (F-04, 3.5). */
@Service
public class PersonListService {

  /** Entries per page (3.5). */
  public static final int PAGE_SIZE = 25;

  private final PersonRepository persons;

  PersonListService(PersonRepository persons) {
    this.persons = persons;
  }

  /**
   * Returns one page of the list.
   *
   * @param query part of the name ("first last" or "last first") or of the person number, ignoring
   *     case; blank finds everyone
   * @param withAnonymized whether anonymized persons are listed too (F-82)
   * @param page the page, starting at 0; empty after the last one
   */
  @Transactional(readOnly = true)
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
  public Page<PersonListRow> list(
      String query, boolean withAnonymized, PersonListColumn column, boolean ascending, int page) {
    // The list shows "last, first", so that must be searchable too.
    String text = query == null ? "" : query.replaceAll("[,\s]+", " ").strip();
    return persons
        .findForList(
            "%" + PersonServiceImpl.escapeLike(text) + "%",
            withAnonymized,
            PageRequest.of(page, PAGE_SIZE, column.sort(ascending)))
        .map(Person::toListRow);
  }
}
