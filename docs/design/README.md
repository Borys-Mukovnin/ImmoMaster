# ImmoMaster design rules (binding)

These rules apply to **every** screen, widget and slide, for humans and AI agents. The look and the UX rules
follow [KoalaUI](https://www.koalaui.com/docs) (its design, not its code): we keep **Bootstrap 5.3** with
server-side Thymeleaf. If a rule here and a habit disagree, the rule wins. If a case is not covered, look up the
KoalaUI page for that element, follow it, and add the rule here in the same change.

**Fixed settings:** theme System / Hell / Dunkel (default System) · density *comfortable* · accent *blue* ·
font *Lato*, self-hosted · icons: [Kubai Icons](https://icons.kubai.design/), line style, coloured · presentation slides: light only.

| Read | For |
|---|---|
| [foundations.md](foundations.md) | colours, theming, typography, spacing, radius, breakpoints, motion, focus |
| [components.md](components.md) | buttons, fields, tables, cards, badges, alerts, dialogs, tabs, navigation |
| [pages.md](pages.md) | shell, page types, dashboard, forms, wizard, login, error pages, slides |

## The ten rules

1. **Colours, fonts, radii and shadows only in `static/css/tokens.css`.** Everywhere else use `var(--ui-…)`.
2. **No `<style>` block and no static `style="…"` in a template.** Computed positions via `th:style` are the only exception.
3. **Use the Bootstrap class first** (`btn`, `form-control`, `table`, `card`, `alert`, `badge`); it already has the look.
4. **Every screen uses `layout/main`.** Only login and error pages are standalone.
5. **One primary button per view.** Everything else is outline; destructive is only for destructive actions.
6. **Lato 400 and 700 only.** No other weight, no other family, nothing loaded from another server.
7. **Spacing on the 4px grid** with `--ui-space-*` or Bootstrap utilities (`mb-3`, `gap-2`).
8. **Both themes must work.** Check light and dark before you finish.
9. **Accessible:** visible label for every field, keyboard operable, never colour alone, text contrast 4.5:1.
10. **German UI text**, short and concrete.

11. **Icons are SVG icons from Kubai Icons (line style).** Never a Unicode character or emoji as an icon.

`DesignRulesTests` checks rules 1, 2, 4, 6 and 11 in `./mvnw verify`. Never weaken that test.

## Where styles live

```
static/css/app.css         imports only
static/css/tokens.css      all design values (light, dark, density)
static/css/fonts.css       Lato @font-face (files in static/css/fonts/, OFL licence)
static/css/icons.css       Kubai line icons as masks (licence: icons-LICENSE.txt)
static/css/base.css        tokens → Bootstrap variables, typography, focus
static/css/layout.css      app shell, page header, login, error pages
static/css/components.css  Bootstrap components
static/css/pages.css       styles of single areas (wizard, reports, ledger, payments)
static/js/app.js           theme, sidebar toggle, confirmation dialog
```

PDF letters (`templates/document/`, `templates/settlement/pdf/`) are print documents and not covered.

## Checklist before you finish a screen

- [ ] Uses `layout/main` with breadcrumbs and `pageHeader`
- [ ] At most one `btn-primary`
- [ ] No literal colour, no `<style>`, no `style=`
- [ ] Labels, hints and errors as in [components.md](components.md#fields)
- [ ] Empty, error and success state exist
- [ ] Checked in light and dark, and at phone width
- [ ] `./mvnw verify` is green
