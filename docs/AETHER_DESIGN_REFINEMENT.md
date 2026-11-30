# ASTRA PHASE 6G: AETHER — Design System & Table Readability Refinement

## 1. Scientific Table Readability Fix (`astra-dark.css`)
- **Root Cause**: Styling `-fx-text-fill` only on `.table-row-cell` allowed JavaFX Modena's `.table-cell` default dark text color (`-fx-text-background-color`) to render nearly black text against dark alternating rows.
- **Fix**: Explicit high-contrast `-fx-text-fill: #EDF2F7` / `-fx-fill: #EDF2F7` on `.table-cell` and `.table-cell .text`, `#FFFFFF` on `:selected` (focused and unfocused), restrained Midnight Black alternating rows (`#090B12` even / `#0E1119` odd / `#151923` hover), and transparent `.table-row-cell:empty` (eliminating empty gridlines across blank areas).

## 2. Professional Button & Surface Hierarchy
- Replaced uniform purple-to-teal gradients on every primary button with distinct visual roles:
  - `.btn-primary`: Solid `#6366F1` / `#818CF8` hover
  - `.btn-secondary`: Graphite `#151923` with `#2C3443` border
  - `.btn-tertiary`: Transparent ghost button
  - Contextual accents (`.btn-gold`, `.btn-emerald`, `.btn-coral`, `.btn-accent-violet`, `.btn-danger`)
- Preserved Midnight Black (`#05070D`) canvas and exact approved `ELYSIAN SIGNATURE` wordmark & 10-division palette.

## 3. OBSERVATORY Master-Detail Reconstruction & Info Panel Fix
- `ObservatoryWorkspaceView` now enforces `minHeight(230)` on the observation results container inside a vertical `SplitPane` (`0.42` default split) with search-within-results, `Expand Results` / `Expand Viewer` / `Default Split` controls, and a dedicated Selected Observation Product detail panel.
- `PlanetaryInfoPanel` uses concise `R⊕`/`R♃`/`km` and `M⊕`/`M♃` unit selectors with `minWidth(USE_PREF_SIZE)` labels and full-value tooltips so no labels truncate.
