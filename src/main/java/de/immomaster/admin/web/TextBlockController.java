package de.immomaster.admin.web;

import de.immomaster.admin.internal.text.TextBlockService;
import de.immomaster.admin.internal.text.TextBlockView;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Pages for the letter texts (F-84, UC-14), ADMIN only. The service enforces the same rule. */
@Controller
@PreAuthorize("hasRole('ADMIN')")
class TextBlockController {

  static final String LIST_VIEW = "admin/text-blocks";
  static final String FORM_VIEW = "admin/text-block";
  private static final String LIST = "redirect:/admin/text-blocks";
  private static final String NOT_FOUND = "Der Textbaustein wurde nicht gefunden.";
  private static final String UNREADABLE = "Die Eingaben konnten nicht gelesen werden.";

  private final TextBlockService blocks;

  TextBlockController(TextBlockService blocks) {
    this.blocks = blocks;
  }

  /** Lists all text blocks with their current text. */
  @GetMapping("/admin/text-blocks")
  String list(Model model) {
    model.addAttribute("blocks", blocks.findAll());
    return LIST_VIEW;
  }

  /** Shows the edit form of a text block. */
  @GetMapping("/admin/text-blocks/{key}")
  String edit(@PathVariable String key, Model model, RedirectAttributes redirect) {
    TextBlockView block = blocks.findByKey(key).orElse(null);
    if (block == null) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    return renderForm(model, block, block.content(), block.version());
  }

  /** Changes the text of a block. */
  @PostMapping("/admin/text-blocks/{key}")
  String update(
      @PathVariable String key,
      @RequestParam(required = false) String content,
      @RequestParam(required = false) Long version,
      Model model,
      RedirectAttributes redirect) {
    TextBlockView block = blocks.findByKey(key).orElse(null);
    if (block == null) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    if (version == null) {
      model.addAttribute("error", UNREADABLE);
      return renderForm(model, block, content, null);
    }
    try {
      blocks.update(key, content, version);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return renderForm(model, block, content, version);
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("stale", true);
      return renderForm(model, block, content, version);
    }
    redirect.addFlashAttribute("success", "Textbaustein „" + key + "“ gespeichert.");
    return LIST;
  }

  private static String renderForm(Model model, TextBlockView block, String content, Long version) {
    model.addAttribute("block", block);
    model.addAttribute("text", content);
    model.addAttribute("version", version);
    model.addAttribute("maxLength", TextBlockService.MAX_LENGTH);
    return FORM_VIEW;
  }
}
