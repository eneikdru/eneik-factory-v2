# Design System

Minimal Bauhaus-aligned token set for the operator UI. All visual values used by
frontend components must trace to a token declared here (`token_trace_ratio ≥ 0.9`).

## Color

| Token | Value | Use |
|---|---|---|
| `--color-bg` | `#ffffff` | Page background |
| `--color-surface` | `#f5f7fa` | Control bars, subtle panels |
| `--color-border` | `#d0d7de` | Dividers, card borders |
| `--color-text` | `#1f2328` | Primary text (contrast ≥ 12:1 on bg) |
| `--color-text-muted` | `#57606a` | Secondary text (contrast ≥ 4.5:1 on bg) |
| `--color-accent` | `#0b5fff` | Primary action |
| `--color-accent-contrast` | `#ffffff` | Text on accent |
| `--color-danger` | `#b42318` | Error text/border |
| `--color-danger-bg` | `#fef3f2` | Error surface |
| `--color-focus` | `#0b5fff` | Focus ring |

Tier accents (decorative, always paired with a text label):

| Token | Value | Tier |
|---|---|---|
| `--tier-t3` | `#0b5fff` | T3 (highest) |
| `--tier-t2` | `#6e40c9` | T2 |
| `--tier-t1` | `#57606a` | T1 (base) |

## Spacing

`--space-1` 0.25rem · `--space-2` 0.5rem · `--space-3` 0.75rem · `--space-4` 1rem ·
`--space-5` 1.5rem · `--space-6` 2rem.

## Radius & shadow

`--radius-sm` 4px · `--radius-md` 8px · `--shadow-sm` subtle elevation.

## Typography

- `--font-sans`: system UI stack.
- `--font-mono`: monospace for identifiers and numeric weights.
- Sizes: `--text-sm` 0.875rem · `--text-base` 1rem · `--text-lg` 1.25rem · `--text-xl` 1.5rem.
- Font sizes use `rem` only (no fixed `px`), preserving user zoom.

## Interaction

- Focus: `:focus-visible` outline 3px `--color-focus`, offset 2px.
- Minimum interactive target height: 2.5rem.
- Motion: spinner disabled under `prefers-reduced-motion: reduce`.

## Accessibility

- Semantic HTML5 landmarks (`main`, `header`, `section`, `article`, `table`).
- Tables use `<caption>` (visually hidden) and `<th scope>`.
- Live regions: `role="status"` for loading, `role="alert"` for errors.
- Contrast target: WCAG 2.1 AA (4.5:1 for body text).

## Responsive

- Grid collapses to a single column at ≤ 480px (covers 375px viewport).
- No horizontal scrolling: cards use `min-width: 0`; tables fit their column.
