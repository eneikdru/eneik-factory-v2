# Design System

Minimal Bauhaus-inspired design system for the operator UI. All visual tokens used by
frontend components trace back to this document.

## Color tokens

| Token | Value | Usage |
|-------|-------|-------|
| `--color-bg` | `#ffffff` | Page background |
| `--color-fg` | `#1a1a1a` | Primary text (contrast vs bg: 16.1:1) |
| `--color-muted` | `#4a4a4a` | Secondary text (contrast vs bg: 8.9:1) |
| `--color-border` | `#d0d0d0` | Dividers, control borders |
| `--color-accent` | `#0b5fff` | Primary action background |
| `--color-accent-fg` | `#ffffff` | Text on accent (contrast: 4.6:1) |
| `--color-error-bg` | `#fdecea` | Error surface |
| `--color-error-fg` | `#8a1c1c` | Error text (contrast vs error-bg: 6.4:1) |
| `--color-focus` | `#0b5fff` | Focus ring |

All text/background pairs meet WCAG 2.1 AA (>= 4.5:1).

## Spacing scale

`--space-1` 0.25rem, `--space-2` 0.5rem, `--space-3` 1rem, `--space-4` 1.5rem, `--space-5` 2rem.

## Typography

- `--font-sans`: system UI stack.
- `--font-mono`: monospace stack for numeric values.
- Sizes in `rem` only (no fixed `px` font sizes) so browser zoom scales correctly.
- `--font-size-base` 1rem, `--font-size-sm` 0.875rem, `--font-size-lg` 1.25rem.

## Radius

`--radius` 6px for controls and cards.

## Interaction rules

- Every interactive element must be reachable by keyboard and show a visible focus ring
  (`:focus-visible` outline 3px solid `--color-focus`, offset 2px).
- Loading states use `role="status"` with `aria-live="polite"`.
- Error states use `role="alert"` and always offer a retry action.
- Animations respect `prefers-reduced-motion`.

## Responsive rules

- Layout stacks vertically below 480px.
- No horizontal scrolling at 375px viewport width.
