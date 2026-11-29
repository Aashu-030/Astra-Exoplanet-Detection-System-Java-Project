# ASTRA Phase 6E: COSMOS Architecture

## Overview
ASTRA COSMOS extends ASTRA NEXUS / PRECISION / HORIZON / ORBITAL into a unified, multi-observatory, multicolored deep-space research workstation (`v1.0.0-SNAPSHOT`), integrating:
1. **COSMOS Multicolored Design System** (`astra-dark.css`, `CosmicBackgroundPane.java`) with workspace-specific deep-space accents (`#090B19`, `#12132C`, `#8B5CF6`, `#2DD4BF`, `#F5C76B`, `#FB923C`, `#34D399`, `#F472B6`).
2. **ASTRA OBSERVATORY** (`ObservatoryArchiveService`, `ObservatoryWorkspaceView`, `ScientificFitsImageViewer`) supporting Kepler/K2, TESS, Gaia, JWST (`NIRCam`, `NIRSpec`, `NIRISS`, `MIRI`), Hubble (`WFC3`, `STIS`, `COS`, `ACS`), and DSS2.
3. **ASTRA SPECTRA** (`SpectraArchiveService`, `SpectraWorkspaceView`, plus ORBITAL Atmosphere tab) supporting Transmission, Emission/Eclipse, Direct-Imaging, and 1D FITS (`x1d`) spectroscopy with strictly classified molecular absorption references.
4. **Standalone 50M Ingestion Engine** (`HorizonStandaloneIngestor` + `scripts/ingest-*.cmd`) with persistent checkpoints, graceful stop signals, and storage quota enforcement.
