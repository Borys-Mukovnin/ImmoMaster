# Components

Use exactly this markup. A component not listed here: take the KoalaUI page of the same name
(koalaui.com/docs/components), build it with Bootstrap and tokens, then document it here.

## Buttons

| Role | Class |
|---|---|
| The one main action of the view | `btn btn-primary` |
| Everything else | `btn btn-outline-secondary` |
| Cancel, quiet link action | `btn btn-link` |
| Destructive (delete, anonymise, storno) | `btn btn-outline-danger`; `btn-danger` only inside the confirmation |

In a row of buttons the primary comes last on the right edge of dialogs and save bars. Labels are verbs
("Speichern", "Person anlegen"). Icon-only buttons (`app-icon`) need `aria-label` and `title`.
`btn-sm` only inside tables.

## Fields

```html
<label class="form-label" for="lastName">Nachname *</label>
<input id="lastName" class="form-control" th:field="*{lastName}" th:errorclass="is-invalid"
       aria-describedby="lastName-error">
<div th:replace="~{layout/fragments :: fieldError('lastName')}"></div>
```

Label above, always visible; a placeholder is only an example. Required: asterisk in the label. The error
replaces the hint (`form-text`). Select (`form-select`) holds a value; a menu runs actions. Checkboxes and
radios use `form-check`.

Look (KoalaUI): 36px, 9px radius, hairline border, darker on hover, brand edge and halo on focus. Checkbox and radio:
16px, ink fill when chosen, never brand. Selects use the token chevron. The hairline of text fields is below 3:1;
`prefers-contrast: more` switches to the strong edge (open point for the spec's WCAG 2.1 AA).

## Loading

`app.js` shows a ghost skeleton (`.app-loading`) over the content when the next page takes more than 150ms:
a table, tiles or a form, chosen from the target address. Pages add nothing. Build any other waiting state from
`.skeleton` bars inside `.skeleton-card`; no spinners, never a blocking overlay.

## Icon motion

Every icon has its own motion from Kubai Icons (the bell rings, the door opens). No scaling or other CSS effects
on top. It plays once on hover, keyboard focus or tap of its link or button; the active menu entry and alert icons
also play when the page appears. `prefers-reduced-motion` switches it off. A new icon needs both files: the SVG for
`icons.css` and `static/js/kubai/line/icons/NAME.js` (kubai-icons 0.22.0, line style, copied unchanged).

## Tables

`<table class="table app-table">` inside `.table-responsive`. KoalaUI data table: no frame or card of its own,
header 34px in muted regular text, rows 48px with hairlines, hover wash, no zebra, no coloured header. A link in a
cell is ink colour with a quiet underline. Amounts: `text-end` or `num`. Totals row: `tr.sum`. Empty: keep the
header and add one row that says why it is empty. Lists longer than 25 rows use the `pagination` fragment.

Narrow screens: never scroll a table sideways. When it does not fit its box, `app.js` adds `.is-stacked`: one block
per row, each value under its column name (taken from `thead`, so every column needs a header text). Pages add
nothing and use no `col-*` widths on cells.

## Cards

`card` > `card-body`; title is an `h2`. No card inside a card. Number tiles on the dashboard: `report-tiles` >
`report-tile` with `label`, `value`, `detail`.

## Badges

`badge text-bg-success|warning|danger|secondary|primary`: soft pill with a word, never colour alone.

## Alerts and messages

`alert alert-success|info|warning|danger`: neutral surface, only the icon carries the colour. Page messages come
from the `messages` fragment. `role="alert"` for errors, `role="status"` for confirmations. Errors the user has
to act on stay on the page.

## Dialog

Destructive or irreversible actions ask first: `data-confirm="Person wirklich löschen?"` on the form or button.
The question names the object.

## Icons

[Kubai Icons](https://icons.kubai.design/), **line** style, MIT. Always:

```html
<span class="icon icon-chevron-right" aria-hidden="true"></span>
```

An icon inside text or a button follows the text; an icon-only control needs `aria-label` and `title`. Colour:
inherit the text colour; status icons use `--ui-success/warning/danger/info`; sidebar icons use the hue of their
menu group (`--ui-hue-*`: Übersicht blue, Stammdaten purple, Vermietung green, Betriebskosten orange, Auswertung
pink). A new icon: take the SVG from `kubai-icons-static` (`svg-line/<name>.svg`) and add `--ui-icon-<name>` and
`.icon-<name>` to `icons.css`. No Unicode characters (`‹ › ▲ ▼ ✔ ✖ ⚠`) and no emoji. Sort direction in tables comes
from `aria-sort`.

## Navigation

Sidebar entries only via the `navItem` fragment; new entry → add its icon in `icons.css`. Tabs:
`nav nav-underline`. Breadcrumbs: `breadcrumb-item` elements in the `pageCrumbs` parameter. Theme choice:
`themeSwitch` fragment: one 32px button that cycles System → Hell → Dunkel; the icon (monitor, sun, moon)
turns in with a short spring, still with reduced motion.
