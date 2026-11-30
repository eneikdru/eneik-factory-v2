# Design System

Minimal Bauhaus-inspired token system for the operator UI. Every visual value used by
frontend components must trace to a token declared in `frontend/src/lib/design/tokens.css`.

## Principles

- **Token traceability.** Colors, spacing, typography, radii, and motion are declared as CSS
  custom properties. Components reference tokens only; no hard-coded hex values or pixel
  font sizes.
- **Accessibility first.** Text/background pairs meet WCAG 2.1 AA (>= 4.5:1). Focus is always
  visible via a 3px outline using `--color-focus`.
- **Responsive by construction.** Layouts stack vertically on narrow viewports and expand to
  grids at `min-width: 768px`. Mobile and desktop renders are intentionally distinct.
- **Perceptual immediacy.** Transitions use `--motion-fast` (90ms), below the 100ms threshold
  at which users perceive a delay. `prefers-reduced-motion` disables motion entirely.

## Tokens

### Color

| Token | Purpose |
| --- | --- |
| `--color-bg` | Page background |
| `--color-surface` | Card / panel surface |
| `--color-text` | Primary text |
| `--color-text-muted` | Secondary text |
| `--color-border` | Dividers and outlines |
| `--color-accent` | Primary action / emphasis |
| `--color-accent-contrast` | Text on accent |
| `--color-focus` | Keyboard focus ring |
| `--color-error-bg` / `--color-error-text` | Error state |
| `--color-tier-t3` / `--color-tier-t2` / `--color-tier-t1` | Tier identity accents |

### Typography

- `--font-body`: system UI stack.
- `--font-mono`: monospace for identifiers and numeric weights.
- Sizes: `--font-size-sm`, `--font-size-base`, `--font-size-lg`, `--font-size-xl` (all rem-based).
- Line height: `--line-height-base`.

### Spacing

`--space-1` through `--space-6` form a consistent scale used for padding, gaps, and margins.

### Radius, elevation, motion

- `--radius-sm`, `--radius-md` for corners.
- `--shadow-card` for subtle elevation.
- `--motion-fast` for state transitions.

## Component conventions

- Interactive controls are native `<button>` / `<input>` elements with associated `<label>`s.
- Status regions use `role="status"` with `aria-live="polite"`; errors use `role="alert"`.
- Tier groups are `<article>` elements labelled by their heading.
- Numeric weights are rendered in monospace with fixed precision for scanability.
