# ASTRA ELYSIAN — Midnight Black Design System

## 1. Surface Hierarchy
- **Canvas**: `#05070D` (Midnight Black)
- **Obsidian**: `#090B12` (Primary cards, sidebar, top toolbars)
- **Carbon**: `#0E1119` (Secondary panels, data tables)
- **Graphite**: `#151923` (Elevated controls, inputs)
- **Gunmetal**: `#1C2230` (Borders, dividers, hover states)
- **Titanium**: `#2C3443` (Active/focused borders)

## 2. Typography & Readability
- **UI**: `Space Grotesk`, `Inter`, system sans-serif
- **Telemetry / Numeric**: `JetBrains Mono`, monospace
- **Contrast**: Primary text `#F5F7FA`, secondary text `#8E9BAE`, muted labels `#6D7A8E`

## 3. Background & Motion Modes
- Implemented in `org.astra.desktop.ui.CosmicBackgroundPane` and `astra-desktop/src/main/resources/css/astra-dark.css`.
- Default mode: `SIMPLIFIED` (Midnight Black `#05070D` with subtle division-keyed ambient glow).
- Optional mode: `CINEMATIC` (with reduced-motion support).
