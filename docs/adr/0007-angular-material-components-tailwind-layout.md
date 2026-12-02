# 0007. Angular Material for components, Tailwind CSS for layout, Material's tokens as the single source of colour

- **Status:** Accepted
- **Date:** 2026-12-02
- **Phase / card:** P1-19 (implemented in P1-14 to P1-16)

## Context
The UI needs accessible interactive components (select, date range picker, paginator, table, dialogs later) and
flexible page layouts (responsive card grid, hero image, skeletons). Building accessible components by hand is slow and
error-prone; writing all layout in component SCSS is verbose and drifts in spacing and breakpoints.

Options considered:

- **A. Angular Material only:** accessible components with a Material 3 theme, but page layout ends up in many small
  SCSS files.
- **B. Tailwind only (with a headless library):** consistent, fast layout, but keyboard handling, ARIA and focus
  management for complex widgets would be ours to build and test.
- **C. Both, with a rule for who owns what.** Risk: two styling systems with two colour palettes that drift apart.

## Decision
We will use **Angular Material for interactive components** and **Tailwind CSS v4 utilities for layout and spacing**.
Material's theme is the **only** source of design tokens: Tailwind's colours are mapped onto Material's system
variables in [`styles.css`](../../frontend/src/styles.css) (`--color-primary: var(--mat-sys-primary)`, …), so
`bg-primary` in a template is the same colour as a Material button. Rules:

- No Tailwind classes that restyle the inside of Material components; customise them through Material's theming API.
- Raw Tailwind palette colours only for status accents that Material has no token for (the event status badges).
- Class order is enforced by `prettier-plugin-tailwindcss`.

## Consequences
- ✅ Accessible components out of the box (verified with Material's test harnesses), and quick, readable layouts in
  templates.
- ✅ One theme change (Material palette, dark mode) updates both systems.
- ⚠️ Two systems to learn, and the boundary needs discipline: a utility that fights Material's own styles is a
  sign the change belongs in the theme.
- ⚠️ Tailwind's preflight reset and Material's styles can collide (typography, buttons); `styles.css` imports order
  and the token mapping have to be maintained when either library upgrades.
- 🔁 Revisit if the design moves away from Material (then a headless library + Tailwind only), or if Material's own
  layout utilities make Tailwind redundant.
