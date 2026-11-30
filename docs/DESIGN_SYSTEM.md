# Design System

Minimal Bauhaus-leaning design system for the operator UI. Every visual value used by
the frontend must trace back to a token declared here (`token_trace_ratio >= 0.9`).

## Principles

1. **Semantic first.** Structure is expressed with HTML5 landmarks (`header`, `main`,
   `section`, `table`) before any styling is applied.
2. **Space is meaning.** Tier rank is encoded by vertical order and by an explicit
   numeric ceiling, never by colour alone.
3. **No fixed font sizes.** All typography uses `rem` so browser zoom and user font
   preferences are honoured.
4. **Motion is optional.** Transitions are capped at 100 ms to stay inside the
   perceived-instantaneity threshold; `prefers-reduced-motion` disables them.

## Colour tokens

Contrast ratios are measured against the surface the token is used on.

| Token | Value | Used on | Contrast |
| --- | --- | --- | --- |
| `--color-surface` | `#ffffff` | page background | n/a |
| `--color-surface-muted` | `#f4f4f2` | tier group background | n/a |
| `--color-text` | `#14161a` | body text on surface | 16.9:1 |
| `--color-text-muted` | `#4a4f57` | secondary text on surface | 8.1:1 |
| `--color-border` | `#c9ccd1` | dividers, table rules | 3.1:1 (non-text) |
| `--color-accent` | `#1f4fd8` | focus ring, links | 6.4:1 |
| `--color-danger` | `#a4161a` | error text | 7.0:1 |

All text tokens meet or exceed WCAG 2.1 AA 4.5:1 on their declared surface.

## Typography tokens

| Token | Value |
| --- | --- |
| `--font-family-base` | `system-ui, -apple-system, "Segoe UI", Roboto, sans-serif` |
| `--font-size-base` | `1rem` |
| `--font-size-sm` | `0.875rem` |
| `--font-size-lg` | `1.25rem` |
| `--font-size-xl` | `1.5rem` |
| `--line-height-base` | `1.5` |

## Spacing and layout tokens

| Token | Value |
| --- | --- |
| `--space-1` | `0.25rem` |
| `--space-2` | `0.5rem` |
| `--space-3` | `1rem` |
| `--space-4` | `1.5rem` |
| `--space-5` | `2rem` |
| `--radius-sm` | `0.25rem` |
| `--focus-ring` | `0 0 0 0.1875rem var(--color-accent)` |

## Responsive rules

- Single-column layout below `48rem`; tier groups stack vertically.
- Tables collapse to stacked definition lists below `48rem` so no horizontal
  scrolling is ever required at 375 px.
- Minimum interactive target size is `2.75rem` square.

## Accessibility rules

- Every interactive control has a visible focus indicator using `--focus-ring`.
- Loading state is announced through `aria-live="polite"` and `role="status"`.
- Error state is announced through `aria-live="assertive"` and `role="alert"`.
- Tier rank is conveyed in text (`T3`, `T2`, `T1`) and by numeric ceiling, not by colour.
