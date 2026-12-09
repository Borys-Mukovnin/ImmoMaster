// Shared behaviour of all pages. Hotspot: change it only in a "shared:" PR.

// A select with data-autosubmit sends its form when the choice changes, e.g. the property selector in the
// header (spec 3.5). Without JavaScript the form has its own button.
document.addEventListener("change", (event) => {
  if (event.target.matches?.("select[data-autosubmit]")) {
    event.target.form.requestSubmit();
  }
});

// Theme: "system" (default), "light" or "dark", remembered in this browser. This script is loaded without
// "defer", so the theme is set before the page is painted.
const darkQuery = window.matchMedia("(prefers-color-scheme: dark)");

function chosenTheme() {
  try {
    return localStorage.getItem("theme") || "system";
  } catch {
    return "system";
  }
}

const themeNames = { system: "System", light: "Hell", dark: "Dunkel" };

function applyTheme(choice = chosenTheme()) {
  const dark = choice === "dark" || (choice === "system" && darkQuery.matches);
  document.documentElement.setAttribute("data-bs-theme", dark ? "dark" : "light");
  document.documentElement.dataset.themeChoice = choice in themeNames ? choice : "system";
  const name = themeNames[document.documentElement.dataset.themeChoice];
  for (const button of document.querySelectorAll("[data-theme-cycle]")) {
    button.title = `Darstellung: ${name}`;
    button.setAttribute("aria-label", `Darstellung: ${name}. Klicken zum Wechseln`);
  }
}

applyTheme();
document.addEventListener("DOMContentLoaded", () => applyTheme());
darkQuery.addEventListener("change", () => applyTheme());

document.addEventListener("click", (event) => {
  if (event.target.closest("[data-theme-cycle]")) {
    const order = Object.keys(themeNames);
    const next = order[(order.indexOf(document.documentElement.dataset.themeChoice) + 1) % order.length];
    try {
      localStorage.setItem("theme", next);
    } catch {
      // Storage blocked: the choice only holds for this page.
    }
    applyTheme(next);
    return;
  }
  if (event.target.closest("[data-rail-toggle]")) {
    const visible = getComputedStyle(document.getElementById("app-rail")).display !== "none";
    setRail(visible ? "closed" : "open");
    return;
  }
  // A click on the dimmed page (the frame itself) closes the drawer on tablet and phone.
  if (drawerQuery.matches && event.target.classList.contains("app-frame")) {
    setRail("closed");
  }
});

const drawerQuery = window.matchMedia("(max-width: 63.99rem)");

function setRail(state) {
  const frame = document.querySelector(".app-frame");
  const wasOpen = frame.dataset.rail === "open";
  frame.dataset.rail = state;
  if (!drawerQuery.matches) {
    return;
  }
  if (state === "open") {
    document.querySelector("#app-rail a").focus();
  } else if (wasOpen) {
    document.querySelector("[data-rail-toggle]").focus();
  }
}

document.addEventListener("keydown", (event) => {
  if (event.key === "Escape" && drawerQuery.matches && document.querySelector(".app-frame[data-rail='open']")) {
    setRail("closed");
  }
});

drawerQuery.addEventListener("change", () => delete document.querySelector(".app-frame")?.dataset.rail);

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

// Loading state: if the next page takes longer than a moment, cover the content with a skeleton and a spinner.
// It never blocks clicks, and it goes away by itself in case the answer was a download.
const loading = { delay: 0, limit: 0, element: null };

function hideLoading() {
  clearTimeout(loading.delay);
  clearTimeout(loading.limit);
  loading.element?.remove();
  loading.element = null;
}

// The ghost page takes the rough shape of the page that is on its way.
function skeletonFor(path) {
  const bar = (name = "") => `<span class="skeleton ${name}"></span>`;
  const box = (name, inner) => `<div class="${name}">${inner}</div>`;
  const head = bar("skeleton-title") + bar("skeleton-subtitle");
  if (/\/(new|edit|password)$/.test(path)) {
    const field = bar("skeleton-label") + bar("skeleton-field");
    return head + box("skeleton-card skeleton-form", field.repeat(5) + bar("skeleton-button"));
  }
  if (/\/(dashboard|reports|admin)?$/.test(path)) {
    return (
      head +
      box("skeleton-tiles", box("skeleton-card", bar() + bar()).repeat(4)) +
      box("skeleton-panels", box("skeleton-card", bar().repeat(5)).repeat(2))
    );
  }
  const row = box("skeleton-row", bar().repeat(4));
  return head + box("skeleton-filters", bar().repeat(2)) + box("skeleton-card", row.repeat(8));
}

function showLoading(path) {
  const content = document.querySelector(".app-content");
  if (!content || loading.element) {
    return;
  }
  const box = content.getBoundingClientRect();
  const top = Math.max(box.top, document.querySelector(".app-header").getBoundingClientRect().bottom);
  const element = document.createElement("div");
  element.className = "app-loading";
  element.innerHTML = '<span class="visually-hidden" role="status">Wird geladen …</span>' + skeletonFor(path);
  Object.assign(element.style, {
    top: `${top}px`,
    left: `${box.left}px`,
    width: `${box.width}px`,
    height: `${window.innerHeight - top}px`,
  });
  document.body.append(element);
  loading.element = element;
}

function expectNextPage(url) {
  hideLoading();
  loading.delay = setTimeout(() => showLoading(url.pathname), 150);
  loading.limit = setTimeout(hideLoading, 8000);
}

function isDownload(url) {
  return /\.(pdf|csv|zip|xml)$|\/export|\/template/i.test(url.pathname);
}

document.addEventListener("click", (event) => {
  const link = event.target.closest("a[href]");
  if (!link || event.defaultPrevented || event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey) {
    return;
  }
  const url = new URL(link.href, location.href);
  const samePage = url.pathname === location.pathname && url.search === location.search && url.hash;
  if (url.origin === location.origin && !link.target && !link.hasAttribute("download") && !samePage && !isDownload(url)) {
    expectNextPage(url);
  }
});

// Registered after the confirmation above, so a form that still waits for the answer does not count.
document.addEventListener("submit", (event) => {
  const action = new URL(event.submitter?.getAttribute("formaction") ?? event.target.action, location.href);
  if (!event.defaultPrevented && event.target.method !== "dialog" && !isDownload(action)) {
    expectNextPage(action);
  }
});

window.addEventListener("pageshow", hideLoading);

// Tables that do not fit are stacked; every cell then needs the name of its column.
function labelCells(table) {
  const head = table.tHead?.rows[table.tHead.rows.length - 1];
  const names = [...(head?.cells ?? [])].flatMap((cell) => Array(cell.colSpan).fill(cell.textContent.trim()));
  for (const section of [...table.tBodies, table.tFoot].filter(Boolean)) {
    for (const row of section.rows) {
      let column = 0;
      for (const cell of row.cells) {
        if (cell.colSpan === 1 && names[column]) {
          cell.dataset.label = names[column];
        }
        column += cell.colSpan;
      }
    }
  }
}

function fitTables() {
  for (const table of document.querySelectorAll(".app-content table.table")) {
    table.classList.remove("is-stacked");
    const box = table.parentElement;
    const style = getComputedStyle(box);
    const room = box.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
    if (table.offsetParent && table.scrollWidth > room + 1) {
      labelCells(table);
      table.classList.add("is-stacked");
    }
  }
}

// Fields side by side start at the same height, also when one of the labels needs two lines.
function alignLabels() {
  for (const row of document.querySelectorAll(".app-content .row")) {
    const labels = [...row.querySelectorAll(":scope > * > .form-label")];
    labels.forEach((label) => (label.style.minHeight = ""));
    const lines = Map.groupBy(labels, (label) => label.parentElement.offsetTop);
    for (const line of lines.values()) {
      const height = Math.max(...line.map((label) => label.offsetHeight));
      line.forEach((label) => (label.style.minHeight = `${height}px`));
    }
  }
}

function fitPage() {
  alignLabels();
  fitTables();
}

document.addEventListener("DOMContentLoaded", () => {
  const content = document.querySelector(".app-content");
  if (!content) {
    return;
  }
  let width = 0;
  new ResizeObserver(() => {
    if (content.clientWidth !== width) {
      width = content.clientWidth;
      requestAnimationFrame(fitPage);
    }
  }).observe(content);
  document.fonts.ready.then(fitPage);
  content.addEventListener("toggle", fitPage, true);
  fitPage();
});

// Animated icons; a separate module, so a failure there never breaks the page.
document.addEventListener("DOMContentLoaded", () => import("./kubai/live.js"));
