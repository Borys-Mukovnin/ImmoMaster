// Shared behaviour of all pages. Hotspot: change it only in a "shared:" PR.

// Confirmation before a form is sent (spec 3.5): put data-confirm="Frage?" on the form or on one of its
// submit buttons. The question is asked in the dialog of layout/main.html.
document.addEventListener("submit", (event) => {
  const form = event.target;
  const submitter = event.submitter;
  const question = submitter?.dataset.confirm ?? form.dataset.confirm;
  if (event.defaultPrevented || !question || form.dataset.confirmed) {
    return;
  }
  event.preventDefault();

  const dialog = document.getElementById("confirm-dialog");
  document.getElementById("confirm-text").textContent = question;
  dialog.returnValue = "cancel";
  dialog.addEventListener(
    "close",
    () => {
      if (dialog.returnValue === "confirm") {
        form.dataset.confirmed = "true";
        form.requestSubmit(submitter);
        delete form.dataset.confirmed;
      }
    },
    { once: true },
  );
  dialog.showModal();
});
