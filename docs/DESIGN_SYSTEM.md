# Design System

Minimal Bauhaus-inspired design system for the operator UI. All visual values used in the
frontend must trace back to a token declared here (target `token_trace_ratio >= 0.9`).

## Color tokens

| Token | Value | Usage | Contrast on `--color-bg` |
|-------|-------|-------|---------------------------|
| `--color-bg` | `#ffffff` | Page background | — |
| `--color-surface` | `#f4f4f4` | Card / tier surface | — |
| `--color-text` | `#1a1a1a` | Primary text | 16.1:1 |
| `--color-text-muted` | `#4a4a4a` | Secondary text | 8.9:1 |
| `--color-border` | `#c8c8c8` | Borders, dividers | — |
| `--color-accent` | `#0b5fff` | Focus ring, links | 4.6:1 |
| `--color-danger` | `#b00020` | Error text | 7.0:1 |
| `--color-tier-t3` | `#0b5fff` | T3 tier accent | 4.6:1 |
| `--color-tier-t2` | `#5a5a5a` | T2 tier accent | 7.0:1 |
| `--color-tier-t1` | `#6b4f00` | T1 tier accent | 6.3:1 |

All text/background pairs above meet WCAG 2.1 AA (>= 4.5:1).

## Typography

- Font family: `system-ui, -apple-system, "Segoe UI", Roboto, sans-serif`.
- Sizes use `rem` only (no fixed `px` font sizes) to preserve scalability.
  - `--font-size-base`: `1rem`
  - `--font-size-sm`: `0.875rem`
  - `--font-size-lg`: `1.25rem`
  - `--font-size-xl`: `1.5rem`

## Spacing

- `--space-1`: `0.25rem`
- `--space-2`: `0.5rem`
- `--space-3`: `1rem`
- `--space-4`: `1.5rem`
- `--space-5`: `2rem`

## Layout

- Single-column stack by default.
- At `min-width: 48rem` the tier groups may render in a responsive grid.
- No horizontal scrolling at 375px width.

## Interaction

- Every interactive element is a native focusable control (`button`, `select`, `a`).
- Focus indicator: `outline: 2px solid var(--color-accent); outline-offset: 2px;`
- Loading state uses `role="status"` with `aria-live="polite"`.
- Error state uses `role="alert"` and offers a retry action.
