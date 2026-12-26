# Working on Spark Weather

Spark ("Spark Weather", `com.sparkweather.app`) recreates the iOS 27 Weather app on Android as pixel art, with real Liquid Glass. Kotlin, Jetpack Compose and AGSL `RuntimeShader`; `minSdk` 33, no fallbacks for older versions, dark only, no API keys.

Read this before changing anything the user can see. The README describes features; this file describes how to keep new work consistent with them. If you change a rule or a shared component, update this file in the same commit.

## The two rules behind everything

1. **Layout and behaviour come from the iPhone.** Sizes, spacing, order, motion and gestures copy iOS 27 Weather, with 1 pt = 1 dp. Work from real screenshots or recordings and measure them; don't work from memory. If an article disagrees with a recording, the recording wins.
2. **Rendering is pixel art.** Everything is drawn on one virtual pixel grid, with stepped edges and 8x8 Bayer dithering. Don't copy the iPhone's smooth rendering, its icons or its wording: write original text.

### Where Spark differs from the iPhone on purpose

- The sky takes 55% of the main screen's height, more than on the iPhone.
- The current weather sits centred between the status bar and the first card.
- A rising or setting sun goes down beside the header's text and not over the edge of the screen, so that a sunset has a sun.
- The night moon keeps its own place and size, and haze may pass in front of it.
- Icons of unselected segments are grey.
- A city opened from the list has no "<" button: the list button in the dock leads back.
- Extra entries exist in the "..." menu: Settings and, in debug builds, Display Lab.
- The Moon sheet glides back to now; the iPhone jumps.

## Look

### Pixel grid

- One virtual pixel is `AppPreferences.pixelSizePx` screen pixels (default 5). Settings > Pixel Size sets it from 1x, which is 2 px, to 4x; the default is 2.5x (`PixelScale`). Never hard-code it: use `LocalGlassBackdrop.current?.pixelSizePx` on the main screen and `LocalPixelCell` in sheets.
- Things too small for coarse pixels, such as small header text and dial ticks, stop growing at a `FinePixels` size (`cellUpTo`, or `coarsest` in `PixelQuantizedBox`). Whatever stands in a row of fixed places, such as the wind arrows over a chart, has its size in dp. Check new elements at both ends of the slider.
- Cells set how fine something is drawn, never how far or how fast it moves. Speeds, sway, spacing and streak lengths are the same on the screen at every Pixel Size: far rain and snow are measured in `FALL_UNIT_PX`, the near ones in density.
- Edges step in whole cells. For plain shapes use `pixelBackground`, `pixelFrame` and `cornerInsets` (`detail/DetailStyle.kt`), not `RoundedCornerShape` fills or anti-aliased paths. Paths and path clips are also slow, because the renderer builds a mask for them every frame.
- Gradients are quantised with the 8x8 Bayer matrix into a few tones (`SkyRamp`). No smooth gradients.
- Large header text goes through `PixelQuantizedBox`, the temperatures in the city list too. Outside the main screen pass it `cell`, or it stays at the finest pixels.

### Type

Use `PixelTheme.typography`; never set a font family yourself. Shared sizes: `MetricText` (with `Modifier.snug`) for the square cards, `SheetText` for detail sheets.

- DotGothic16 is the pixel font, for card headings and by default for all smaller text.
- Inter is for the large header: city, temperature, conditions.
- `TypographyMode.HYBRID_PIXEL_SANS` is a readability option that switches the smaller text to Inter. Headings stay pixelated. Check text in both modes.
- In times only AM/PM is set small (`withSmallPeriod`). Units such as mm, km and % are full size on the main screen.

### Colour

Use `PixelWeatherPalette` on the main screen and `DetailColors` in sheets. Several of their colours change with Increase Contrast, so read them where you draw and don't copy their values. White text must stay readable on every sky: glass caps the brightness of what is behind it, so keep that cap.

### Icons

All icons are string grids in `PixelWeatherIcons.kt`: `PixelWeatherIcon(kind)` for weather (20x18) and `PixelTinyIcon(name)` for interface icons (mostly 20x20).

- Reuse an existing icon if there is one. No vector drawables, no Material icons, no emoji.
- New ones share the style of rain, sun and snowflake: chunky, simple, few tones, optically centred, light from the top left. Draw them at their real proportions; squashed icons have been rejected before. Something round, such as a sun, gear or dial, is exactly as wide as it is tall, its hole or pupil included.
- Weather icons and the launcher icon are approved artwork. Show the maintainer a picture and get a yes before changing any of them.
- Launcher icon: a calm close-up of a glass storm cloud with a blurred bolt. The themed (monochrome) version is a whole soft-glass cloud.

## Liquid Glass

Glass refracts what is really behind it, on the pixel grid. Don't imitate it with a translucent fill, and don't write a new glass shader before checking this table. Everything is in `core/shaders` unless noted.

| Need | Use |
|---|---|
| Card on the main screen | `PixelLiquidGlassCard`; a square metric card is `MetricCard` (`app/MetricCards.kt`) |
| Round or pill button | `PixelLiquidGlassCircleButton`; on a city's screen `FreezableGlassCircleButton` |
| Search field or capsule | `PixelLiquidGlassCapsule` |
| Icon selector (cloud, drop, wind) | `PixelLiquidGlassSegmentedPill` |
| Text selector in a sheet | `PixelLiquidGlassToggle`, or `SegmentedToggle` (`app/detail`) |
| On/off switch | `PixelLiquidGlassSwitch`, or `PixelSwitchRow` (`app/Accessibility.kt`). Its track changes colour when the thumb arrives at an end, never on the way; the setting changes once, on release. On is the iPhone's green for every switch (`GlassSwitchStyle.On`), not our blue accent |
| Slider | `PixelLiquidGlassSlider` |
| Small chip or bead | `PixelLiquidGlassControl` with `trackGlassTouch` |
| Panel with text or other controls | `PixelLiquidGlassPanel`, `PixelGlassControlPanel` |
| Menu | `MenuHost`, `rememberMenuTrigger`, `GlassMenus` (`app/detail/MenuTrigger.kt`) |

How it works:

- `HoistedBackdropHost` draws the sky and provides `LocalGlassBackdrop`: the sky at virtual resolution, a small blurred copy shared by all cards, and the whole scene.
- While pages move, the next picture of the sky is painted in bands, one per frame, and shown when it is complete (`SkyBands`). While the sun gives way to the moon, or the moon to the sun, and as long as the disc really moves, the pictures follow each other without a pause and in fewer bands, so that it does not skip up the sky (`SkyPace`). A page that is only held keeps the usual pace. That is the least: while the sky changes between two cities, `SkyBudget` learns from the GPU times Android reports how few bands fit into a frame, and a phone that has the time paints a new sky in every frame. At rest the sky is painted in one go.
- Between two cities, the weather itself changes in stages with the finger (`SkyTransition`, `SkyDirector`, `PagerSky`)—stopping precipitation, moving the sun or moon and light, gathering or clearing clouds, then starting the new precipitation—and follows the same stages on a clock when a city's weather changes in place. Jumps (app start, opening from the city list) show the new sky at once.
- The sun follows the iPhone's arc by the share of the day that has passed (`SkyDisc`, `dayProgress`): in over the left edge, in the middle at the top at midday, out over the right one. The numbers are measured on three iPhone screenshots.
- Rain and snow fall down the picture and to the side the phone is tilted to (`FallLean`), at both depths alike. With the phone upright rain falls straight down, whatever the wind; only snow drifts a little with it. Only the sideways tilt counts, so a phone tipped back or lying on a table changes nothing. A level phone gives exactly the upright picture, and so does Settings > Immersive Effects > Gravity Effects when off: that one switch rules the lean and the water on the glass, through `ScreenGravity.isEnabled`, and no motion sensor listens. What moves is added up over time (`SkyFlow`): never multiply the time by a speed or a slope that can change, or everything in the air leaps.
- Snow sways slowly at both depths: a flake makes less than one wide arc on its way down. Faster looked like dancing.
- With the screen turned towards the ground, rain and snow come out of the picture and land on the inside of the glass (`DropTilt`, `GlassHits`, `GlassDrops`): see Water on the glass below.
- Cards are cheap frosted glass over the shared blurred sky. Their sky, frost and light are layers of their own: a card that only moves is not recorded again. Floating controls refract the full scene, so text and icons bend at their rims.
- Glass outside that host needs a backdrop: `RecordedBackdropProvider` with `recordBackdropOnce`. Several small controls side by side share one blur (`FrostedBackdrop`, `rememberSoftBackdrop`), since the number of blurs costs more than their size.
- Glass must never sample itself.
- The resting edge of cards and of the selector's track is only ever light. A dark contour there reads as a black outline on a bright sky.
- Buttons, capsules and menus are told from what is behind them by their lighter body (`clearGlass`, the curve measured on the iPhone), not by a bright border: their edge (`glassEdge`) is only a faint glint along the top and the bottom. The PDF says diagonal and a weaker bend; `GlassClearStyle` follows a screenshot of the iPhone instead.
- A rainbow appears only at the edges of a lifted lens, not on resting glass.
- Lifted lenses stretch what is behind them out to their left and right ends. An approved look is corrected in place, not redrawn.
- **On/off switches** follow the iPhone's: a line of the track's colour runs along the lens' rim, the thumb can be pulled some 12 dp past either end, and every touch turns the switch over on release, also one held still or pulled against its own end (`GlassSwitchMotion.letGo`).
- Touched glass lights up evenly as if from behind, and gives elastically towards the finger (`TouchShine.kt`).
- Whatever depends on how the phone is held asks the one `ScreenGravity` (`rememberScreenGravity`): `listen(this, true)` only while it is needed, then `read(frameNanos)` once a frame. Don't register sensors yourself. The Display Lab sets a pose in place of the sensor.
- `AppPreferences.tintAmount` is the user's glass opacity: 0 (default) is clear, 1 is milky. New glass must follow it; see `GlassClearStyle`, `GlassControlStyle` and `GlassPanelStyle`.
- Compiling a shader takes milliseconds. Never do it while drawing, and share one between elements that come in numbers (`SharedGlass`).
- Create shaders with `hdrAwareShader(...)`, not `RuntimeShader(...)`, unless they only move pixels around.

### Water on the glass

Hold the phone above you, screen down, and it rains onto the glass: drops splash, sit, slide to whichever edge is lower and run off; snowflakes land, melt from the tips and leave a small drop. Settings > Immersive Effects > Gravity Effects turns it off, and so does Reduce Motion: then nothing of it runs.

- **Only the screen-down side counts.** `DropTilt.towards` is 0 for a phone held upright, tipped back or lying on its back, with a dead zone of about 7 degrees past upright, and eases in from there. Everything else follows from that one number: how much streaks foreshorten (near rain in `PrecipitationSimulation`, far rain in the sky shader), how many drops land, and nothing at 0. Never add a second switch or a jump to it.
- **Physics** is `GlassDropSimulation`: plain arrays, dp and dp³, a fixed step of 1/120 s, no allocation. A drop is pinned until its weight along the glass beats the hold of its contact line, so big drops go first and tiny ones never; water is neither made nor lost (`water() + dried + ranOff`). `DropPull` says where they run: the true pull facing down, straight down the picture otherwise, so drops left on the glass run off when the phone comes upright.
- **Optics** are worked out on the CPU, once per cell (`GlassDropRaster`, `DropOptics`: Snell, total reflection for the dark rim, Fresnel), into one int per cell. `GLASS_DROPS_AGSL` only looks up what a cell shows, in steps through the Bayer matrix. The scene behind is drawn for it one pixel to a cell.
- **Cost.** `GlassDropOverlay` exists only while there is water, redraws only while it moves, and its frame loop sleeps when the sky is dry and the glass too. At most 128 drops and beads, and no new drops on a glass that holds 40, or 60 in a downpour.
- **It lies under the cards, the dock and menus**, takes no touches, and does not move or stretch with the pages. Cards are glass and shelter their content: water is seen only beside them and on the header, cut at a card's edge as the card moves (`GlassDropShelter`, from the same `WeatherCardBoundsRegistry` that rain goes by). It refracts `sceneLayer`, so it must stay outside it, and the cards are cut out rather than drawn over it. Behind a card the water goes on as soft moving light: it is painted into the shared sky just before the frost's blur (`drawWaterBehindFrost`), on the sky's ticks, so it costs no pass of its own. Keep it faint enough for the grey figures over it.
- **Haptics** (`GlassDropHaptics`, `DropTickGate`): a tick far lighter than a button's for a drop that lands, lighter still for snow, never two within 90 ms and about three a second in steady rain, six in a downpour. Above light rain (`downpourOf`) more drops stay, every small one splashes, and those are felt too, softly: it should be like standing under an umbrella. Drops land, and are felt, at intervals drawn by lot (`FastRandom.wait`) and in waves (`Gusts`): an even rate or a fixed limit ticks like a clock. Sent as touch feedback, so the system's setting decides, and silent while Vibrations is off in Settings.
- Look at a change offline first: `GlassDropPreview` renders the simulation over any screenshot (`DROP_PREVIEW_OUT`, `DROP_PREVIEW_BG`, `DROP_PREVIEW_PX`).

### Approved: do not change

- **The selector bubble** in `PixelLiquidGlassSegmentedPill` and `PIXEL_SEGMENTED_LENS_AGSL`. Icons keep their size inside the lens, colours split only at its left and right edges, and the track inside is a soft step of shade without a border line. Springs (damping/stiffness): 0.82/240 moving, 0.88/900 dragging, 0.78/280 lifting. After any change to shared glass code, hold a drag half way between two icons and compare it with a picture from before.
- **Menu motion** in `GlassMenuMotion.kt` and `GlassMenuStretch.kt`. The numbers are fitted to iPhone recordings, so change them only with such a recording at hand.

### Frozen glass

In a city below 0 °C (`tempExactC`, unrounded and never the displayed unit) the glass buttons of its dock ice over.

- **Existing glass stays untouched.** Frost is a picture that lies between the usual glass and its icon (`FreezableGlassCircleButton`); no glass shader knows of it. The only thing it changes in `PixelLiquidGlassCircleButton` is how far the glass gives way to a drag, through `yieldTo`, which is null for everyone else.
- The selector bubble, cards, menus, sheets, the map and the city list never freeze. Cards were tried with frost and stay clear.
- All numbers of the look and the pull are in `FrozenGlassStyle`; tune them there. The frost is subtle: a second look should find it. The middle stays clear for the icon.
- `FrostField` draws the frost once per step of strength into a bitmap with one pixel per cell. No shader, and nothing per frame at rest.
- `CityFrost` moves it with the pages by `PagerSkyPosition`, like the sky, and is read only while drawing.
- A pull far beyond a tap breaks the ice. `ThawedGlass` remembers it per city and button until the process ends, and never on disk.
- An unknown temperature is no frost. To test, Display Lab sets a temperature for the ice of the last city seen, and for nothing else.

### Lightning

A thunderstorm mostly flashes inside its clouds; about one strike in five is a bolt (`StormSchedule`).

- **A bolt grows.** `StepLeader` grows it from a seed the way a stepped leader does: tips advance together, fork and keep apart. On screen it is a snap: the leader comes down in uneven steps for 100 to 150 ms, the return stroke races up from the ground and is the brightest moment by far, branches go out first, and some bolts flicker once or twice down the channel alone. All of it is over in about half a second (`StrikeTimeline`). Every cell knows when the leader and the stroke reach it (`BoltRaster`), so drawing only compares with a time and no branch is there before its fork.
- **Made once per strike, never per frame.** `SkyLightning` has the channel and its light made on another thread before the strike is due (`StrikeArt`). `CloudScatter` works out how the clouds scatter it, on a coarse map: a line light, Beer-Lambert, Henyey-Greenstein and octaves for multiple scattering. The shader only multiplies by its own cloud density and the stroke's brightness.
- **`CloudField` repeats the shader's clouds in Kotlin.** Change `sampleCloudDens` and it must follow.
- **A storm between two strikes costs what any sky does.** Lightning's shader code is in `SkyLightningShader.kt` and goes into a second copy of the sky (`withStrikes`), drawn only while something is lit. Add to it there, at the `//@strike:` marks, never to the plain sky.
- **Limits.** Never more than three rises of light in a second (`MOST_PULSES`, `MIN_QUIET_S`) and never a white screen: the sky goes up to `STRIKE_PEAK` only where the light reaches. The channel comes down beside the header (`KeepClear.HEADER`), and the cloud right behind it is held back (`keepReadable`). None under Reduce Motion, and none begins while the weather changes.
- **Glass** takes the stretch of the channel nearest to each piece (`SkyLights.lightningBeside`). No glass shader knows of bolts.
- **Felt** is only a bolt, with its return stroke, on a city's own screen at rest (`LightningControl.mayBeFelt`). It is one strong kick and a short fading rumble (`ThunderScore`), never a knock per flicker, played by `ThunderHaptics` with what `HapticMeans` finds: primitives, else amplitudes, else one long buzz and ever shorter ones. Use `HapticMeans` for new effects too, and never choose by phone model.
- **HDR.** A storm asks for `STORM_HEADROOM` for as long as it lasts, never per strike. The channel's core takes all of it (`LightLevel.LIGHTNING`), branches less by their current, and the other lights of that sky keep their usual room.
- Display Lab strikes a bolt or a cloud flash on demand.

### Menus

Every menu grows out of its button and shrinks back into it, and the button is hidden meanwhile. To add one:

1. Create it with `rememberMenuTrigger(host, glass, content) { MenuSpec(...) }`.
2. Put `turnsIntoMenu(trigger)` on all of the button; this measures and hides it.
3. Call `trigger.open()` on tap, and add `opensMenu(trigger)` for press, slide and release.
4. Make sure the screen draws `GlassMenus(host, glass)` last.

The stretch, highlight, haptics, cancelling and Reduce Motion then come for free. Don't use `DropdownMenu` or Material dialogs.

## Screens and their parts

- **Portrait only**: both activities are locked to it in the manifest. Android ignores the lock on tablets and unfolded phones, so layouts must still not break when they are wide.
- **Main screen** (`Phase1ShowcaseScreen.kt`; the name is historical): pager of cities, collapsing header, hourly card with the selector, 10-day card, map card, metric cards, footer, dock.
- **Start** (`StartState.kt`, `MainActivity.kt`): the splash screen stays until the stored cities, forecasts and settings are read, so the first frame is the right city with its own sky. Never draw a stand-in scene and then replace it. A city without a forecast yet has an empty sky with the real sun or moon, "--" and no cards (`clearSky`, `isLive = false`).
- **City pages** (`CityPage.kt`): the pages beside the current one are built ahead, one part per frame, while the pager rests (`PageAssembly.kt`). Nothing on a page may read which page is current, and new data waits for the end of a swipe (`awaitRest`). A new card becomes a part in `CityPagePart`, and a card that is long because of what lies outside the window is two (`FirstPicture`): the first frame composes only what it shows, with the full room for the rest. Pages further away than next door stop at what fills the screen.
- **Cards** keep their title pinned while they slide under the header: use `PinnedCardColumn` and `CardPinning.kt`.
- **Ends of a scroll** stretch with Android's own overscroll effect everywhere, and not at all under Reduce Motion. Don't switch it off or imitate it. Glass may refract a layer that has stretching content inside. Rain and snow are drawn apart from the pages, so `SceneStretch` stretches both layers alike: the pager and its pages report to it (`ofPager`, `ofPage`) instead of drawing an effect of their own. Never share one overscroll effect between scrolls: each page takes its own from `ofPage`, or Compose crashes when a page comes back. Whatever else is drawn over the cards from outside must use it too.
- **Scrubbing the dots** (`PageScrub.kt`): a finger moved along the dock's middle button changes the city every 18 dp, right for the next one, with a tick and the dot at once. The pages follow on one spring for the whole scrub (`PageGlide`), so a new goal never costs them their speed; the sky and the ice go to the scrub's goal. A tap still goes to the first page, but never after a scrub.
- **City list** (`WeatherLocationsScreen.kt`) and the pinch or tap morph between it and a city (`WeatherMorphContainer.kt`). It is composed ahead behind the city, part by part (`CityListPart`), after the pages are done.
  - **Living skies** (`CitySkies.kt` in `core/shaders`): each card is a window onto the top of its city's own sky, drawn by the main screen's sky shader and always moving, in edit mode too, as on the iPhone. `asCardSky` changes a few numbers of that shader for a wide, low card, and `CardSky` puts the sun or moon in it; change the main sky and look at the cards too. Each city has its own stars and its own moment of the clouds, or neighbours with the same weather look copied. Lightning only flashes in the clouds there. A sky is painted for the full card and only cut off where the card gives up room, as in edit mode: painting it anew for every size between costs the motion its frames. All cards share the compiled shaders and one clock and have together no more cells than the main sky, which stands still meanwhile. At rest they are painted in one frame per tick; from a touch until things have settled they take turns. They stand still under a sheet, while the list is hidden and under Reduce Motion. Widgets don't use them: see Widgets below.
  - **Edit mode** (`EditMotion.kt`) is one spring for everything, fitted to a recording of the iPhone: cards go from 121 to 70 dp and give up 36 dp at each side, their content stays where it is and is cut off below, and the controls slide in from outside the screen. "My Location" only gets lower. The search bar stays, and the check mark is on plain glass.
  - **Swipe to delete** (`SwipeToDelete.kt`, sizes in `SwipeBin`): the card stands 70 dp aside for the red bin, which stretches as it is pulled further; a card pulled almost out of the row deletes its city on letting go. The minus of edit mode opens the same bin. Only one is open at a time.
  - **No city twice** (`SamePlace.kt`, `LocationList.kt` in `core/model`): as on the iPhone, the city one is in cannot be added, nor one that is in the list. Its search result has a check mark for the "+", says where it is and opens that card. A saved city the phone comes to is hidden behind "My Location", which stands for it on every page, dot, card and map pin. It is never deleted for that: `allLocations` is what is stored, `savedLocations` what is shown, and once the phone leaves, the city is back in its place. Edits go through `LocationList.afterEdit`, so that hidden cities survive them. Widgets and their city picker know all stored cities, because a widget of a city stays there and one of "My Location" does not.
  - **The same city** means the same name within the reach of a city of that population, so a suburb with its own name always can be added. Names in two scripts cannot be compared, nor can a place Android has no name for: then it is 5 km. Two saved cities go by the search's id first. An airport is only ever itself, and the Los Angeles that stands in before the phone is located counts for nothing.
- **Detail sheets** (`app/detail/`): `DetailSheetShell` is the frame. Build pages from `SectionTitle`, `DetailCard`, `ValueRow`, `OptionRow`, `Footnote` and `PixelDivider`, and charts with `PixelChart`. Axes come from `niceAxis` and `temperatureAxis`.
- **Moon** (`MoonDetailSheet.kt`, `MoonTimeline.kt`, `MoonAstronomy.kt`): surface and terminator turn together by the lunar axis of the shown moment minus the sky's lean (parallactic angle) of the present. The lean stays at now while the dial moves; both were measured on the iPhone. The main screen's card has the same tilt, calendar thumbnails always have lunar north up, and the night sky's moon doesn't tilt. The return button is on the left in the future and on the right in the past.
- **Map** (`app/map/`): own renderer for OpenFreeMap vector tiles and Open-Meteo grids, with its own morph from the card. The full map is drawn by a shader (`WeatherMapShader`) and its card on the main screen by `MapFilm` on the CPU, cell for cell alike: change one and you change the other.
  - **Opening view**: the window grows over bare ground. The dock reuses a complete opening view (`StageKey`), but only a plate with card labels can seed the card. Nearby pins have their own frame in `MapControlPart`; Reduce Motion builds everything at once. `nearMap` prepares pins just before they come into view. Reserve wave badge space in both layouts for the full playback, not per hour. A card keeps its picture until the next one is ready. Like on the iPhone, only rain starts to play by itself, on opening and on switching to it, and not under Reduce Motion.
  - **Snow twinkles** (`MapSnow`): flakes fade out and others fade in elsewhere, in stepped tones, each with its own phase and lifetime. Nothing drifts. A flake throws a faint glow on the four cells beside it, also across the edge of its block, and shines above white in HDR.
  - **Thunderstorms flash** (`MapFlash`, `LightningSchedule`): never a drawn bolt, only its light scattered by the precipitation around it, dithered, small and sparse, with a white spark of a few cells in the middle while the stroke is at its brightest. A place sees at most two strokes a second and no flash is ever larger than about 60 dp; keep it that way.
  - **The overlay stays while the map moves.** Under a finger, a fling or a flight the forecast on screen only travels along; the next one is read when the map rests, and never replaces a fuller one with gaps (`mayReplace`, `isWeatherReady`).
  - **Opening and closing must not miss a frame** (`MapMorph`). A page is many screens long, so it fades as one picture of what the screen shows (`fadesBehindMap`), and while it does, the sky behind its frost stands still and the scene is not kept as a texture (`isFading`). The controls are set up, and taken down, one per frame while the box is at rest. Under the open map the page stays there with no opacity, because making it anew costs more than keeping it.
  - **The ground is painted at one pixel per cell** and enlarged by an effect (`MapCells`). That effect runs again whenever the window's clip changes, so it has a texture around it while the window moves.
  - Snow and flashes run by the clock, playing or paused, cost nothing where the forecast has neither, and are off with Reduce Motion.
- **Widgets** (`app/widget/`): pictures that the launcher shows, in full-size pixels, because a launcher blurs whatever it enlarges.
  - **A placed widget never changes by itself.** The three forecast widgets of version 1.2 are drawn by `WidgetRenderer` and `PixelSkyPainter` as they were, pixel for pixel, as long as `WidgetSettings.look` is null, which is what a missing setting means. The wave badge of the medium one stays directly left of the weather icon. New looks are only ever a choice in the setup screen, or a widget of their own. Never rename, move or remove a provider, raise a minimum size, or change what `WidgetStore` has stored: that takes widgets off people's home screens (`WidgetManifestTest`, `WidgetStoreTest`).
  - **Everything else** goes through `WidgetPainter`, which knows nothing of Android: a `WidgetKind` and a `WidgetSubject` in, pixels out. Text and instruments are drawn first (`TileFace`, `MoonFace`, `WaveFace`, `ForecastFace`, `DetailsFace` on a `WidgetCanvas`), the ground behind them last (`WidgetGround`), because it keeps rain, stars and dither away from letters. A card of the app becomes a tile through `TileReader`, with the texts and units of the card.
  - **Sizes** come from the launcher, one picture for each. `TileLayout`: a round bead on one cell, a pill in one row, the square card, and the card with the coming hours beside it. The parts of a pill keep `ROW_GAP_DP` between them, measured from the end of the longest text.
  - **Looks**: Sky is closed. Glass is a dark, partly clear pane: Android gives a widget no picture of what is behind it, so it cannot blur or refract, and must not pretend to. A soft shade lies behind the words, or small ones are lost on a busy wallpaper; it goes away as the slider goes to clear. Tinted takes the wallpaper's colors from Android, which sees only alpha, so light goes into the front picture and shade into the back one.
  - **Skies, sea and Moon** are worked out on the CPU: `StillSky`, `StillSea` and `StillMoon` in `core/shaders`. The first and the last repeat a shader in Kotlin: change `PixelWeatherSkyShader` or the Moon's shader and they must follow.
  - **The sea is approved: correct it in place, never redraw it.** `SeaSurface` adds up wave trains by the forecast's height, `StillSea` lights them. It moves as a film of 80 small pictures (`WidgetFilm`) that the launcher turns over by itself, so the app never wakes for it. A film is made only in `WidgetFilmWorker`, and only when its `FilmStamp` changed, or in the setup screen for its preview, from which the widget takes it over (`FilmOffer`); without one, under Reduce Motion or with Moving Water off there is a still picture of the same sea.
  - **A film is long work for a phone**: in the background Android gives it two slow cores, and stops it when the phone is warm. So it can stop at any picture and go on from there (`WidgetStudio.Making`), and stops as soon as its worker is told to. At Pixel Size 1x a film took a Snapdragon 845 85 seconds at first; what depends only on the distance is worked out once (`StillSea.Looks`), and all that is known of a place on the water lies side by side in memory. Measure on a phone, never on an emulator, and compare the pictures bit for bit.
  - **Data**: only what is stored, and no request beyond the app's own rules (`Widgets.needsFetch`). Waves among other things are left out where there are none; a widget of nothing but waves says so and lets the user choose another city.
  - **Newer Android** only behind a check of the version, never of the phone: from 15 on the picker shows the user's own city (`WidgetPickerPreviews`), before it the pictures in `drawable-nodpi`. `WidgetPreview` makes those: run it again when a look changes.
  - **Look at a change offline first**: with `WIDGET_PREVIEW_OUT` set, `WidgetPreview` draws every widget at every size on several wallpapers.
- **Display Lab** is for development. Release builds hide it, unless built with `-PdisplayLab=true` to measure speed (`HAS_DISPLAY_LAB`).

## Data and wording

- **Never show invented data.** A missing value is "--" or an honest empty state, and cached or demo data is labelled as such.
- **A stored forecast is read for the present** (`ForecastNow.kt`, `readAt`), by the app and the widgets alike, so nothing on screen reads a fetched snapshot directly. All downloaded hours are stored, and `readAt` hands on the next `SHOWN_HOURS`. Past hours and days drop out; current conditions older than `CURRENT_VALID_MS` come from that hour of the forecast, and what the hourly forecast lacks is null and shows "--". The app moves on at each return and on the hour (`PresentForecast.kt`), between swipes and without any request.
- **Weather is asked for by age** (`RefreshPolicy.kt`, `KeepForecastsFresh.kt`): at launch, at each return and while the app is in front, only cities whose forecast is older than `REFRESH_AGE_MS` (15 minutes), moved, missing or in the old 24-hour format, the visible one first. `RefreshGate` holds back after a failure (`namedWaitMs`: the server's `Retry-After`, else until the hourly or daily limit starts anew, the daily one at 00:00 UTC; else a growing wait), so nothing retries in a loop; that wait is stored (`RequestHold.kt`), so restarting the app does not ask again either. What the user asks for (the dock button, a new city) always goes out and never asks the gate.
- Every measurement goes through `UnitFormat` and follows the user's units. For differences use `tempDifference` and `precipDifference`, so they match the rounded figures on screen.
- Clock times follow the phone's 12/24-hour setting and the city's time zone.
- Lightning on the map is shown only where and when the hourly forecast's `weather_code` is a thunderstorm (95 to 99) and there is precipitation to light up. A place without a code has no storm.
- Open-Meteo counts a map point as one call only up to ten variables, where a variable counts once per model asked for. The hourly map request has six; the 15-minute one has two for four models and no room for a third.
- **Wave height** (`MarineForecast.kt`, `MarineRequests.kt`, `WaveHeightCard.kt`, `WaveScreen.kt`): Open-Meteo Marine supplies the hourly significant wave height, from a sea cell within 30 km or not at all.
  - **Age only says when to ask again**: after three hours, or a day for a place without a sea. Stored hours are shown, also offline, for as long as they cover the moment and belong to the place (`isFor`: within 5 km of where they were asked for, and on the same side of the 30 km limit). Past them there is nothing. A failed or held request takes nothing away; a place that has moved loses its old coast at once.
  - **The card is there only with a reading for the present hour** (`coversHour`), unlike any other card. Without one it is gone, with no "--" and no gap, and comes back by itself. Inside the sheet, an hour the forecast lacks is a gap in the chart and "--" in its row.
  - **The weather never waits for the marine server.** It is shown and stored first, and `refreshWaves` adds the waves when they come, after `awaitRest`. The app and the widgets both write, so whoever stores one keeps the newer of the other (`withNewestWaves`).
  - **Holds** follow `RefreshGate`, in a gate of their own: only what the server answered outlives a restart, a request without an answer holds back its own city alone, and what the user asks for always goes out.
  - **Shown** through `UnitFormat`: feet where distances are in miles, else meters, with axes round in that unit. `isCoastal`, never the present hour, decides whether a map leaves room for a badge. Map pins use the playback hour; cards and widgets use the present one. In a widget the high and low, the status and a location warning come before the badge, which is left out where it does not fit.
  - **The sheet** goes through `HourlyScreen` with five local dates of marine samples. In fractional zones clip the UTC intervals at midnight; `ChartBars` uses the same edges for drawing, scrubbing and haptics, and every bar keeps at least one column.
  - **Icons**: `wave` follows the tint, for headers; `wave_blue` is for badges. Widgets draw the same `WaveIconGrid` and `WaveIconPalette`.
- Sources are Open-Meteo (weather, marine, air quality, archive, geocoding), SunCalc and OpenFreeMap. Keep their credits visible, and go through the repositories in `core/data`, which cache and respect Open-Meteo's free quota. Don't add requests per frame, per card or per recomposition.
- Explanations are short, plain and our own.

## Languages

- **All user-visible text lives in one place:** `app/src/main/res/values/strings.xml` for English (including `<plurals>` and widget strings), grouped by screen with comments, and `app/src/main/res/values-<lang>/strings.xml` for each translation (such as `values-uk/strings.xml`). No other module defines string resources: `core/model` and `core/data` return enums or values and `app/` turns them into text.
- **Never put user-visible text in Kotlin** (the developer-only `DisplayLab.kt` is the only exception). Read strings through `stringResource` / `pluralStringResource` in Compose and `AppStrings` / `Context.getString` elsewhere, and never resolve resources per frame inside draw code.
- **No language branches or custom translation tables:** never write `if (language == "uk")`. Dates, months, weekdays and numbers come from the locale of the texts, `AppStrings.locale` (`java.time`, `LocalizedDates.kt`), and names of places from `ShownLanguage`; never from `Locale.getDefault()`, which mixes two languages on a phone in a third one; network, disk and shader formatting stay `Locale.US` / `Locale.ROOT`.
- **Adding a language** means adding one `app/src/main/res/values-<lang>/strings.xml` file with all keys, placeholders and required plural forms. AGP's `generateLocaleConfig = true` (with `app/src/main/res/resources.properties`) exposes it in Android's per-app language picker automatically. `python3 tools/check_translation.py values-<lang>` finds missing keys, broken placeholders and plural forms, and names texts that are much longer than the English.
- **The order of things is part of the text:** dates (`date_*`), a percentage (`percent`, with `AppStrings.percent`) and two sentences of one paragraph (`sentence_after_sentence`) have patterns of their own in `strings.xml`. Never join texts, or a number and "%", in Kotlin. Don't break lines at spaces alone: Chinese and Japanese have none.
- **Narrow places:** the column of day names (`today_short`), the hourly strip, card titles and the notes of the square cards set a text smaller where it does not fit (`fittedTo`). Use that for new ones too.
- **Pixel font glyphs:** text drawn in DotGothic16 needs its letters in `core/designsystem/src/main/res/font/dotgothic16_regular.ttf` (made by `tools/extend_dotgothic16.py` from the original font and GNU Unifont: Cyrillic at Latin width, Latin letters with marks, Korean, simplified Chinese). A test fails when a text uses a letter it lacks, small or capital. Map area labels fall back from Silkscreen to DotGothic16 when a glyph is missing.
- **Checks** (`LocalizationResourcesTest.kt`): one test compares every `values-*/strings.xml` against English (same keys, same placeholders, complete plural forms), and a second fails if Kotlin files in `app/` pass literal English strings to UI text calls. Android trims texts: write a space at either end as `\u0020`, which a third test checks.

## Settings every new element must respect

Read `LocalAccessibilityStyle`:

- `reduceMotion` (also on when Android's animations are off): no large moves, a plain fade instead. Rain and snow don't lean, and no motion sensor listens. No water lands on the glass.
- `reduceTransparency`: near-opaque glass without refraction.
- `increaseContrast`: brighter secondary text and visible edges.

**Vibrations** (Settings, on by default) silences everything that can be felt. It sets `isHapticFeedbackEnabled` of the window's view (`ObeyVibrations`), so `performHapticFeedback` follows by itself. Whatever uses the `Vibrator` directly must ask `view.isHapticFeedbackEnabled` first, and send its effects with `USAGE_TOUCH` so that Android's own switch counts too.

Also give controls a content description, a role and a 48 dp touch target. HDR is experimental and off by default: only light sources, their light in glass, touched glass, and on the map the middle of a flash and the brightest snowflakes may go above white. SDR must look exactly the same as without it. Both its switch and HDR Intensity (`HdrIntensity`, shown while HDR is on) are in Settings > Immersive Effects. The slider ends where the faintest light (`FAINTEST_HEADROOM`) takes all the display can give by the highest ratio Android reports (`hdrIntensityEnd`), but never below 100% or above 300%, which is also its end where Android does not tell. The intensity multiplies only what is above white: 100% is the tuned look, so tune at 100%, and pass every new HDR brightness through `LightLevel.atIntensity` or `LightLevel.shown` with `HdrLight.intensity`.

A layer holds only the room the display had when its texture was made, and Android drops the texture of whatever is not drawn. So `HeadroomTracker` is told when room is given back (`reset`) and when the sky comes back into view (`onLayersMade`), and remakes the layers for more; otherwise light is cut off at white and the sun loses its dither.

**Never add workarounds for a specific device.** Use capabilities that Android reports.

## Performance

The target is a smooth 60 fps on a Snapdragon 845, a 2018 phone, and more where the screen allows.

- **Optimise without changing the look.** Never simplify the sky, clouds, glass or blur, or freeze refraction, to gain frames.
- Read fast-changing state in draw or layer lambdas, not in composition. Don't allocate per frame.
- A frame loop that follows the finger reads the finger anew in every frame, and is never restarted by it (no `collectLatest` or effect keyed on the position). A new loop spends its first frame on setting its clock, so under a finger that moves in every frame nothing moves at all, although no frame is late (`GlassSwitchMotion.follow`).
- Shaders run at virtual pixel resolution and are then enlarged with nearest-neighbour. Elements at rest must cost nothing.
- Prefer one shared blur or offscreen layer to several.
- The renderer keeps about ten screens' worth of textures and drops the rest, to upload or make them anew in the next frame. A trace then shows the same `Texture upload` in every frame. Large pictures that are drawn all the time go into a `HARDWARE` bitmap, which is not counted, and a layer nobody sees gets no texture.
- **A start is judged on a fresh install.** Until Android compiles an app, days later perhaps, its code is interpreted and several times slower, and in a debug build it always is. So nothing composes more than a few cards' worth in one frame, and nothing that can wait shares a frame with something else. Look at a start in a Perfetto trace, on a release build installed but not compiled.
- Whatever shaders the first seconds need are drawn in the first frame, under the splash screen: one that is new to the second frame stops it for as long as it compiles.
- Debug builds are slow. Measure a release build (it needs signing before you can install it), compiled first with `adb shell cmd package compile -m speed -f com.sparkweather.app`, using `adb shell dumpsys gfxinfo com.sparkweather.app`. Compare old and new alternately, because phones slow down as they warm up.

## Code

```text
app/                 screens, cards, detail sheets, map, widgets
core/model/          plain models, units, preferences
core/data/           network, caches, astronomy, location
core/designsystem/   theme, fonts, icons
core/shaders/        sky, moon, precipitation, Liquid Glass
```

- Match the code around you: small focused files, `internal` by default, named constants with the reason for their value, short comments that explain why.
- Keep arithmetic (layout, springs, formatting) in plain functions with unit tests beside the module.
- "Sunset" in the code means the weather event. `PixelWeather*` class names describe the art style and stay.
- Avoid new dependencies.

### Build and test

Needs JDK 21 and the Android SDK. In a new worktree, copy the git-ignored `local.properties` first.

```bash
./gradlew --parallel :app:assembleDebug testDebugUnitTest
```

For a phone that somebody uses, make the fast build, with the Display Lab and signed with your debug key, so it goes over a debug build and keeps its data:

```bash
./gradlew :app:assembleRelease -PdisplayLab=true
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell cmd package compile -m speed -f com.sparkweather.app
```

The APK for GitHub is built with `./gradlew :app:assembleRelease -PreleaseKey=<properties file>`: signed with the release key, which never enters the repository, and without the Display Lab. Raise `versionCode` each time. It cannot go over a build signed with a debug key. To put the Display Lab on a phone that has the published app, and keep its data, give both `-PdisplayLab=true` and `-PreleaseKey`; never publish that one.

Releases go through R8, which shrinks and optimises but renames nothing (`app/proguard-rules.pro`). Code that is found by its name at run time needs a rule there, and a look at the release build.

The build and test command must finish with no Kotlin warnings and all tests passing. `LiveEndpointsTest` is skipped unless `LIVE_OPEN_METEO` is set, as it uses real quota.

### Before you call it done

1. Build and unit tests pass.
2. You have seen it on a real phone, in motion where it moves: the glass needs a GPU, and layout previews don't show it.
3. A picture beside the iPhone's shows the same layout.
4. You checked a bright and a dark sky, and both typography modes if there is text. For a new control, also Reduce Motion, Reduce Transparency and Increase Contrast.
5. The selector bubble still looks the same if you touched shared glass.
6. You say plainly what you did not check.

### Testing on someone's phone

- It may be a personal phone. Touch only Spark. Before each tap, check that Spark is in front and no notification covers it.
- Force-stop Spark when you finish; its animated sky heats the phone.
- If several agents share a phone, only one may use it at a time, because every branch installs the same package. Each phone has a lock: a folder outside the repository that all agents agree on, for example `~/.spark-phones/<phone>.lock`.
  - **Take it** before installing: `mkdir <lock>`, which works for only one agent even if two try at once. Then write your task into `<lock>/owner`.
  - **If it exists**, someone else has the phone. Do other work, or wait in the background until `mkdir` succeeds.
  - **Hold it** for one short session, about five minutes. Before every install, launch, tap or force-stop, cleanup scripts included, check that `owner` still names you.
  - **Give it back:** force-stop Spark, close your device session, then delete the folder.
  - Never delete someone else's lock. If one is older than 20 minutes, report it.
- Stop only processes you started, by process ID. Never use `pkill` or `killall`.

### Git

- Work on a branch or worktree. Merge into `main` only finished work that builds and passes its tests.
- Commit subjects say what changed for the user, in plain words, such as "City list temperature at the iPhone's 38 pt height".
- The repository is public. Keep personal data, device identifiers, local paths, and Apple's screenshots and recordings out of it. That includes where a contributor lives: use Los Angeles or another large city in defaults, tests and screenshots, and check that "My Location" doesn't show in pictures you commit.
