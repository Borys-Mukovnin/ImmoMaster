// Rental unit form (F-02, BR-01, spec 3.5): the living area is required for apartments, so its label
// gets the "*" and the field becomes required as soon as "Wohnung" is chosen. The server checks again.
(() => {
  const type = document.getElementById("unitType");
  const area = document.getElementById("livingArea");
  const label = document.querySelector('label[for="livingArea"]');
  if (!type || !area || !label) {
    return;
  }
  const update = () => {
    const required = type.value === "APARTMENT";
    area.required = required;
    label.textContent = required ? "Wohnfläche *" : "Wohnfläche";
  };
  type.addEventListener("change", update);
  update();
})();
