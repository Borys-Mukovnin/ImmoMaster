// Turns the static mask icons into Kubai's animated line icons: every icon has its own motion
// (icons.kubai.design). line.js, line-motion.js and line/icons/ are copied unchanged from kubai-icons 0.22.0
// (MIT, see LICENSE). Without this script the static icons simply stay.
import { animateLine } from "./line.js";

let count = 0;

// The stylesheet says which icon an element shows (--icon-name), so there is one source for it.
function iconName(element) {
  return getComputedStyle(element).getPropertyValue("--icon-name").trim();
}

function addIcon(parent, name, extra = "") {
  const span = document.createElement("span");
  span.className = `icon icon-${name} ${extra}`;
  span.setAttribute("aria-hidden", "true");
  parent.prepend(span);
  parent.classList.add("has-live-icon");
}

async function animate(span) {
  const { default: icon } = await import(`./line/icons/${iconName(span)}.js`);
  const markup = icon.markup.replaceAll("__K__", `ki${++count}`); // mask ids must be unique on the page
  span.innerHTML = `<svg viewBox="0 0 24 24" fill="none" focusable="false">${markup}</svg>`;
  span.classList.add("is-live");

  const motion = animateLine(span.firstElementChild, icon);
  const play = () => {
    motion.hover(false);
    motion.hover(true);
  };
  const stop = () => motion.hover(false);
  const trigger = span.closest("a, button, summary, .alert") ?? span;
  trigger.addEventListener("pointerenter", play);
  trigger.addEventListener("pointerleave", stop);
  trigger.addEventListener("focusin", play);
  trigger.addEventListener("focusout", stop);
  trigger.addEventListener("click", play); // touch, and the theme button's next icon

  // Once when the page appears: where you are, and what needs attention.
  if (span.closest(".app-sidebar a.active, .alert")) {
    play();
    stop();
  }
}

for (const link of document.querySelectorAll(".app-sidebar a")) {
  addIcon(link, iconName(link));
}
// Only alerts that draw their icon through the stylesheet; the dashboard alerts carry their own .icon.
for (const alert of document.querySelectorAll(".alert:not(:has(.icon))")) {
  addIcon(alert, iconName(alert), "alert-icon");
}
document.querySelectorAll(".icon").forEach((span) => animate(span));
