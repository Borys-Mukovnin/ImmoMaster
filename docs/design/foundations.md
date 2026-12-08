# Foundations

Source: koalaui.com/docs/foundations (theming, colors, typography, spacing, breakpoints). Values: `static/css/tokens.css`.

## Theming

`static/js/app.js` sets `data-bs-theme="light|dark"` on `<html>`. The choice (System, Hell, Dunkel) is stored
in the browser; *System* follows the operating system live. Never use `prefers-color-scheme` in CSS and never
write a rule that only works in one theme.

## Colours (by role, never by value)

| Token | Use |
|---|---|
| `--ui-background`, `--ui-card`, `--ui-popover` | page, card, floating surfaces |
| `--ui-muted` | quiet fill (switch track, read-only field) |
| `--ui-accent` | hover wash on rows |
| `--ui-foreground`, `--ui-body`, `--ui-muted-foreground` | headings and values · running text · labels and hints |
| `--ui-border`, `--ui-input` | hairlines · borders of fields (3:1, deliberately darker than KoalaUI) |
| `--ui-brand`, `--ui-brand-hover`, `--ui-brand-soft`, `--ui-link` | primary action, selection, links |
| `--ui-success`, `--ui-warning`, `--ui-danger`, `--ui-info` (+ `-soft`) | status ink and status fill |
| `--ui-canvas*` | the dark rail and the login side panel |

Brand colour means "act here" or "selected". It is not decoration. Status colours always come with text or a symbol.

## Typography

Lato 400 and 700. Body 14px (`--ui-text-sm`), line height 1.43.

| Element | Size |
|---|---|
| H1 (page title, one per page) | `--ui-text-3xl` (30px) bold |
| H2 (card or section) | `--ui-text-lg` (18px) bold |
| H3 | `--ui-text-base` (16px) bold |
| Labels, hints, subtitle | muted; hints `--ui-text-xs` |
| Figures | tabular numbers, right-aligned in tables |

Headings use `text-wrap: balance`. No uppercase text except the small group labels in the sidebar and the `.eyebrow`.

## Spacing and layout

4px grid: `--ui-space-1/2/3/4/6/8/12`. Comfortable density: control 36px (small 32px), card padding and card gap
24px, table cell padding 12px. Content never scrolls sideways; wide tables go into `.table-responsive`.

## Radius and elevation

Controls 9px (`--ui-radius-control`), sheet and alerts 12px, cards and dialogs 15px, badges full. Nested corners are
concentric (inner = outer minus gap). Cards: 1px ring plus `--ui-shadow-xs`; only dialogs and drawers use `--ui-shadow-lg`.

## Breakpoints (mobile first)

`sm` 40rem · `md` 48rem · `lg` 64rem · `xl` 80rem · `2xl` 96rem. Layout changes of our own CSS happen at `lg`:
below it the sidebar becomes a drawer and two-column layouts stack.

## Scrollbars

No visible scrollbars anywhere (set once in `base.css`). Scrolling must keep working; never use `overflow: hidden`
to cut content off.

## Motion and focus

Transitions only for colour, 150ms; everything off with reduced motion. One focus ring for all controls
(2px, 2px offset, `:focus-visible`); fields additionally show a brand edge while focused. Never remove the
outline without a replacement and never use a positive `tabindex`.
