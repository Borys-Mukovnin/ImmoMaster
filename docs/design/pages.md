# Pages

Source: koalaui.com/docs/sections and /docs/pages.

## App shell (every page after login)

Dark rail (256px, brand, menu groups, account at the bottom) beside a rounded sheet. The sheet has a sticky
header (sidebar toggle, breadcrumbs, theme button, alerts) and the content. On phones the breadcrumbs are hidden.

Below `lg` (tablet and phone) the sidebar is a floating drawer: 8px inset, rounded, surface colours of the theme,
brand and account separated by hairlines, the page behind it dimmed. It closes by Escape, a click outside or the
toggle, and never pushes the content. This comes from `layout/main`;
pages never rebuild parts of it.

## Content order

1. `pageHeader` (H1, short subtitle, actions on the right, the primary one last)
2. `messages`
3. Filters or tabs
4. The content: table, cards or form

| Page type | Rule |
|---|---|
| Report overview | link cards (`report-links`): icon, name, one sentence, chevron |
| Report | header, then filters in a `filter-bar` row, figures as tiles, table |
| List | header with "anlegen" as primary, filter row, table, pagination |
| Detail | header with the object's name, facts in cards, related tables below |
| Form | one column or a two-column grid inside a card, at most ~48rem wide per column; buttons below, primary + "Abbrechen" |
| Wizard | numbered step bar, one card per step, "Zurück" left, "Weiter" right |
| Dashboard | stat tiles first, then charts and lists in a 2:1 grid |
| Settings | grouped cards, one save action per card |

## Login

Split screen: form (max 24rem, logo, H1, lead line, fields, full-width primary button, theme button) and a dark
panel with one sentence; the panel disappears below `lg`.

## Error and notice pages

`status-page`: eyebrow, H1, one sentence on what happened, one button back to the start page.

## Empty state

Say why it is empty; title of at most five words without a full stop; one action.

## Presentation

Same tokens, Lato and accent blue, **light only**. One message per slide, title top left, generous space,
numbers as stat tiles, screenshots from the light theme.
The deck is `docs/praesentation/praesentation.html` (it uses `tokens.css` directly).

## Responsive rules

Check every page at 360, 768, 1100 and 1440px: no horizontal page scroll, nothing outside the content sheet.
Boxes may shrink (`min-width: 0`), button rows wrap, fields of one line start at the same height (`app.js` evens
out wrapped labels), filter fields share the line on phones.
