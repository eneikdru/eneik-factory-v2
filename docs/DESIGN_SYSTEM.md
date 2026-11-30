# Design System

Minimal design system for the operator UI. All visual values are declared as CSS custom
properties in `frontend/src/lib/styles/tokens.css`; components must reference tokens rather
than hard-coded values.

## Color

| Token | Value | Use |
| --- | --- | --- |
| `--color-bg` | `#ffffff` | Page background |
| `--color-surface` | `#f5f6f8` | Grouped surfaces |
| `--color-border` | `#c9ced6` | Dividers, table rules |
| `--color-text` | `#14181f` | Primary text (contrast vs `--color-bg`: 16.1:1) |
| `--color-text-muted` | `#4a5260` | Secondary text (contrast vs `--color-bg`: 7.6:1) |
| `--color-accent` | `#1f4fd8` | Primary actions (white text contrast: 6.3:1) |
| `--color-focus` | `#b45309` | Focus ring |
| `--color-error-bg` / `--color-error-text` | `#fdecec` / `#8a1c1c` | Error surface (contrast: 7.1:1) |
| `--color-tier-t3` / `-t2` / `-t1` | `#1f4fd8` / `#0f766e` / `#6b4f1d` | Tier accent bars |

All text/background pairs meet WCAG 2.1 AA (>= 4.5:1).

## Typography

- Base family: `--font-family-base` (system UI stack).
- Sizes are expressed in `rem` only; no `px` font sizes.
- Scale: `--font-size-sm` (0.875rem), `--font-size-base` (1rem), `--font-size-lg` (1.25rem),
  `--font-size-xl` (1.5rem).

## Spacing

`--space-1` (0.25rem) through `--space-8` (2rem), 4px-based scale.

## Shape

`--radius-sm` (0.25rem), `--radius-md` (0.5rem), `--border-width` (1px).

## Interaction

- Every interactive element is a native focusable control (`button`, `input`).
- `:focus-visible` renders a 3px `--color-focus` outline with 2px offset.
- Loading state uses `role="status"` with `aria-live="polite"`; errors use `role="alert"`.
- Motion respects `prefers-reduced-motion`.

## Responsive

- Layout is single-column and stacks vertically below 375px.
- Tables scroll horizontally inside their own wrapper only; the page itself never scrolls
  horizontally.
