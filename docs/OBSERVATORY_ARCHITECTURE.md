# ASTRA OBSERVATORY, JWST & Hubble Integration

- **Service**: `org.astra.astronomy.observatory.ObservatoryArchiveService`
- **Interfaces**: Official NASA MAST Name Resolver (`Mast.Name.Lookup`) and CAOM Positional Search (`Mast.Caom.Filtered.Position`) with SSRF allowlist (`mast.stsci.edu`, `exoplanetarchive.ipac.caltech.edu`, `vizier.cds.unistra.fr`) and 250 MB download cap.
- **JWST**: Recognizes `NIRCam`, `NIRSpec`, `NIRISS`, `MIRI` calibrated products (`calib_level >= 2`) and separates public vs proprietary observations.
- **Hubble**: Recognizes `WFC3`, `STIS`, `COS`, `ACS` calibrated imaging and extracted spectral products.
- **Scientific FITS Viewer**: `ScientificFitsImageViewer` supports Linear, Log, Asinh, and Z-Scale stretches, Grayscale/Viridis/Inferno/Cividis/Coolwarm colormaps, zoom/pan/rotation, pixel & WCS readout, and histogram visualization without mutating raw arrays.
- **Direct Imaging**: Distinguishes coronagraphic / unresolved point sources (e.g. `HIP 65426 b`, `HR 8799`) from ORBITAL artistic renders.
