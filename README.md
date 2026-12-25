# Pixel Weather (Android)

A high-DPI **pixelated, Bayer-dithered** Android Weather app inspired by Apple's iOS 27 Weather design, rendered natively with **Kotlin**, **Jetpack Compose**, and **AGSL `RuntimeShader`** (`minSdk = 33`, zero blur fallbacks).

Every atmospheric gradient, cloud layer, star, glass refraction bevel, rain splash, snow drift, and water bead is locked to a crisp virtual pixel grid (`2px` default on `1080p` → `540×1080` virtual canvas).

---

## Live Device Screenshots

Captured wirelessly on a real **Xiaomi Mi MIX 2S** (`1080×2160`, `2.75×` density, Snapdragon 845 / Adreno 630, Android 13 / API 33):

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/heavy-rain.png" width="210" alt="Heavy Rain with splashes and droplets"/><br/><b>Heavy Rain</b><br/><sub>Terminal-velocity rain, card splashes &amp; glass beads</sub></td>
    <td align="center"><img src="docs/screenshots/snow-caps.png" width="210" alt="Snow with 3-tone card-top caps"/><br/><b>Snow</b><br/><sub>3-tier flakes &amp; scalloped 3-tone snow caps</sub></td>
    <td align="center"><img src="docs/screenshots/clear-night.png" width="210" alt="Clear Night with cross stars and moon"/><br/><b>Clear Night</b><br/><sub>Curated pixel cross stars &amp; cratered Moon</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/bento-scrolled.png" width="210" alt="Scrolled cards and dock refraction"/><br/><b>Scrolled &amp; Dock</b><br/><sub>Full-scene foreground refraction &amp; square Bento tiles</sub></td>
    <td align="center"><img src="docs/screenshots/pill-refraction.png" width="210" alt="Segmented pill lifted lens drag"/><br/><b>Lifted Glass Lens</b><br/><sub>Crystal pill droplet actively dragging across tabs</sub></td>
    <td align="center"><img src="docs/screenshots/live-weather.png" width="210" alt="Live Open-Meteo weather in Los Angeles"/><br/><b>Live Data (Open-Meteo)</b><br/><sub>Real-time forecast, 24h hourly &amp; 10-day outlook</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/bento-grid.png" width="210" alt="Full squared Bento weather grid"/><br/><b>Squared Bento Grid</b><br/><sub>UV, Solar Arc, Wind Compass, Pressure &amp; more</sub></td>
    <td align="center"><img src="docs/screenshots/moon-card.png" width="210" alt="Moon phase card and live footer"/><br/><b>SunCalc Moon Card</b><br/><sub>Live illumination, moonset &amp; next full moon</sub></td>
    <td align="center"><sub><i>Coming in Phases 3–5: horizontal city pager with 2-finger pinch-to-close physics, 3D pixelated Moon with watch-crown haptics, and radar map.</i></sub></td>
  </tr>
</table>

---

## Visual & Physics Highlights

- **Native 6-Stop Bayer Volumetric Sky Shader (`PixelWeatherSkyShader.kt`):**
  - Evaluated directly on the virtual pixel grid (`540×1080` at `2px`) with a 2-step volumetric light march toward the sun/moon: Beer-Lambert optical depth, multi-scatter powder effect, and Henyey-Greenstein forward scattering (`g = 0.68`) silver linings.
  - Quantized strictly through recursive `8×8` ordered Bayer dithering into curated 6-stop ramps across 8 weather states (`Heavy Rain`, `Cloudy Night`, `Clear Day`, `Sunset`, `Thunderstorm`, `Snow`, `Fog`, `Clear Night`) with Bayer-dissolve transitions.
  - Luminous `fbm3` cratered Moon, sparse 3-tier pixel-art `+` cross stars with calm twinkle, lightning bolts, and fast far-field atmospheric rain mist.
- **Native AGSL Liquid Glass Optics (`PixelLiquidGlassShader.kt`, `PixelLiquidGlassComponents.kt`):**
  - **Zero-FBO frosted cards:** Shared compact `180×360` hardware-blurred sky layer paired with `CARD_GLASS_OVERLAY_AGSL` (pixelated rounded corners, opposing `+45°/-135°` specular rims, dark flank contour).
  - **Full-scene refractive dock buttons:** Circular `60.dp` buttons sample `sceneLayer` so scrolled cards, text, icons, and range bars bend, magnify, and chromatically split inside the glass rim, with damped elastic drag-stretch.
  - **Crystal lifted-lens segmented pill:** Local `pillTrackLayer` eliminates background bleed-through while the held lens magnifies and refracts the icons underneath during relative drag.
- **60 Hz Zero-Allocation Precipitation & Card Physics (`PixelPrecipitationOverlay.kt`):**
  - Batched into a single `Canvas.drawVertices` call on an independent sibling `RenderNode` above `sceneLayer` and below `overlayChrome` — keeping the sky/card layer cool at 24 Hz (`delay(38L)`).
  - **Rain:** Desynchronized terminal-velocity streaks (`0.45–0.85s` viewport transit), wind slant, and real parabolic micro-splashes (`2–4` per hit, `g = 1500 px/s²`) off registered card top edges.
  - **Snow:** 3-tier fluttering flakes that accumulate into per-card 1D heightfields (`2 × pixelSizePx` bins, neighbor smoothing, rounded-corner taper, 3-tone shading, ~3.5s melt decay).
  - **Window-glass droplets:** Card-local beads that condense, grow under surface-tension pinning, break away at critical mass, steer within a `52 × ±28 px` attraction cone to absorb smaller droplets, and shed tiny pin-beads down the glass.
- **Custom Pixel Icons & Selectable Typography (`PixelWeatherIcons.kt`, `PixelWeatherTheme.kt`):**
  - High-DPI `20×18` weather icons and optically centered `20×20` UI/dock icons.
  - Live switch between **Crisp Pixel Sans** (`DotGothic16`) and **Hybrid Pixel + Sans** (`Inter`), with quantized tall hero typography (`PixelQuantizedBox`).

---

## Real-Device Performance

Measured on **Xiaomi Mi MIX 2S** (Snapdragon 845 / Adreno 630, Android 13 / API 33, `1080×2160`) via `adb shell dumpsys gfxinfo com.pixelweather.app` over a 4s steady-state window:

| Build | Rendered (4s) | Janky | GPU 50th / 90th / 99th | Saturated (`4950ms`) | Scratch RenderTargets |
|---|---|---|---|---|---|
| Phase 1 Heavy Rain (v3.3) | 246 (~60 fps) | 1 (0.41%) | **13 / 15 / 16 ms** | **0** | 18 (53.08 MB) |
| Phase 2 Live + 12 Bento Cards | 142 | 0 missed vsync | **12 / 17 / 17 ms** | **0** | 18 (51.08 MB) |

AGSL / runtime errors: **0** on both builds.

---

## Architecture

```text
ios-weather-pixelated/
├── app/                   # MainActivity, live weather screen, full squared Bento grid & tuning lab
├── core/model/            # Serializable domain models, units, saved locations & fallback data
├── core/data/             # Open-Meteo Forecast/AQI/Geocoding, SunCalc, WAL SQLite cache, DataStore, GPS
├── core/designsystem/     # Theme, bundled SIL OFL fonts, 20x18 / 20x20 pixel icons
└── core/shaders/          # Bayer sky shader, Liquid Glass AGSL, 60 Hz precip physics
```

---

## Building & Running

- **Requirements:** JDK 21, Android SDK with `compileSdk = 37.1` (`minSdk = 33`), Gradle wrapper included.
- **Build debug APK:**
  ```bash
  ./gradlew :app:assembleDebug --no-daemon
  ```
- **Install on an Android 13+ device:**
  ```bash
  adb install -r app/build/outputs/apk/debug/app-debug.apk
  adb shell am start -n com.pixelweather.app/.MainActivity
  ```

---

## Roadmap

- [x] **Phase 1:** High-DPI Bayer volumetric sky, native AGSL Liquid Glass optics, 60 Hz precipitation / splash / snow-cap / glass-droplet physics, live Shader & Font Lab.
- [x] **Phase 2:** Live Open-Meteo Forecast/AQI/Geocoding API, `commons-suncalc` astronomy, WAL SQLite offline cache, DataStore preferences, GPS `LocationManager`, full squared Bento grid (AQI, UV, Solar Arc, Wind Compass, Precipitation, Feels Like, Humidity, Visibility, Pressure, Moon Phase).
- [ ] **Phase 3:** Horizontal pager, saved Locations list & search, shared-element morph, and 2-finger scale + translate + twist-rotation pinch-to-close spring physics.
- [ ] **Phase 4:** All 9 interactive detail modal sheets, **3D pixelated Moon** with watch-crown haptic scrubbing.
- [ ] **Phase 5:** MapLibre Compose + OpenFreeMap + RainViewer radar overlay.
- [ ] **Phase 6:** Accessibility overrides, Glance home-screen widgets, release polish.

---

## License

Released under the [MIT License](LICENSE).
