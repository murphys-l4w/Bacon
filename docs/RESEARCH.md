# Why Void Launcher feels smooth — and how Bacon turns that into a One UI-style launcher for mid-range phones

This document records the research behind Bacon's motion design, the platform limits a third-party launcher runs into on Android/Samsung phones, and what was actually verified. It was written in December 2026.

> **Method.** Void Launcher (Navoto01 / AnonLab) is closed source and proprietary: its README says *"The software is closed-source. Unauthorized redistribution, modification, reverse engineering, or commercial use … is strictly prohibited."* We did **not** decompile, extract, or copy anything from it. Everything below about Void comes from its public GitHub README, its public issue tracker, and its public Play Store listing. Everything about Bacon is original code in this repository.

---

## 1. What Void Launcher says publicly

Repository: [github.com/Navoto01/VoidLauncher](https://github.com/Navoto01/VoidLauncher) ("A modern, highly animated and customizable launcher for Android", ~86 stars, no license, README last updated December 2026; Beta 7 line, published on Google Play).

Its README describes the following pillars:

- **Liquid Glass aesthetic with real-time shaders** — "true translucent materials with hardware-accelerated background blur, vibrancy saturation boosting, and optical lens refraction", plus an adaptive luminance system that picks frosted glass, smoked dark acrylic or tinted surfaces from the wallpaper underneath. Its settings list blur radius, saturation, lens distortion and chromatic aberration controls with live preview.
- **Monarch G2 squircle geometry** — continuous-curvature icon masks instead of plain rounded rectangles; 27% curvature for 1×1 icons, interpolating to a 20 dp radius for larger cards.
- **Fluid spring physics** — "Momentum & Elastic Springs: every swipe, bounce, sheet reveal, and app launch responds with natural mass, damping, and velocity"; scroll-end haptic ticks; adjustable spring stiffness/damping in settings.
- **Seamless app launch transitions** — "apps smoothly expand directly out of their homescreen icons with matched geometry and depth."
- A large feature surface around that core: 4-way 2D free app resizing, multi-app selection, 3D parallax wallpapers, a dual wallpaper engine, an AI quick-search box, a custom lockscreen, a control centre, a private space, and an in-app real-time frame-rate monitor.

The README is a feature/design document, not a technical one: it does not publish the architecture, rendering pipeline, language, or frame-budget numbers.

### What the public issue tracker shows

The open issues on the repository (as of 21 December 2026) are a useful counterweight to the README:

- Compatibility crashes on older or non-mainstream devices: *"Crash on Huawei P Smart 2019 (Android 10) — NoSuchMethodError"* (#6), *"Crash in A9: NoSuchMethodError"* (#16), *"Doesn't work on Huawei devices"* (#5), *"Not working on Android 7…"* (#9).
- Stability around Android lifecycle/settings: *"Crash (NullPointerException) when returning from settings as app list reloads"* (#22), *"Home screen icons randomly become smaller"* (#19), *"Widgets not working"* (#8, #13, #11).
- Monetisation/quality reports such as *"Graphics Quality cannot be changed, rewarded ad fails with AdMob error code 3"* (#7).
- A user-raised security alert, *"Security Alert: Trojan Hiddad.BDM detected in current release"* (#4). This is an unverified third-party scanner allegation on a closed-source build; it is cited here only because it illustrates the trust cost of shipping a large, unauditable APK from outside the Play Store.

None of this takes away from the design achievement — Void is clearly a polished, ambitious launcher. But for our goal (**smooth on a Galaxy A54 5G / low-end hardware**) the lesson is that the feature surface and always-on GPU effects are also the source of fragility. We want the *perceived smoothness* of Void's core motion, not its weight.

---

## 2. Why Void's core motion reads as "very smooth"

Distilling the README and general motion-design practice, five things make launches and navigation feel fluid:

1. **Spatial continuity (matched geometry).** The eye tracks *where* a thing goes. If an app opens by growing out of the icon you actually touched, instead of cutting to a new screen, the brain reads the whole change as one continuous object. Void promises exactly this ("expand directly out of their homescreen icons with matched geometry and depth"), and it is the single biggest contributor to the "fancy" feeling.
2. **Springs with carried velocity, everywhere.** Springs give mass and settle smoothly; carrying the finger's release velocity from a swipe into the spring makes the UI feel physically connected. Linear or fixed-duration keyframes feel mechanical by comparison.
3. **Generous, continuous surfaces.** Frosted glass, rounded squircles and one consistent corner language hide hard edges and make every transition feel like material transforming rather than windows appearing.
4. **Effects that flatter motion.** Blur, luminance adaptation, parallax, sheen and small particle accents add depth. At 120 Hz, haptics and overscroll reinforce the sense of speed.
5. **No main-thread stalls.** No matter how pretty the animation is, one dropped frame at the hand-off ruins the illusion.

The catch is that items 3–4, done at runtime on every frame (real-time blur/refraction shaders, luminance sampling), are exactly what costs GPU time and battery on a mid-range phone — and what caused a nontrivial share of Void's compatibility reports. That is the trade Bacon deliberately re-engineers.

---

## 3. What Android actually lets a third-party launcher animate

A launcher is not a system component; it is a normal app that happens to hold the `android.app.role.HOME` role. On a Samsung phone running One UI:

| Stage | Owner | Can Bacon control it? |
| --- | --- | --- |
| Home screen, pages, drawer, settings, popups | Bacon | **Yes** — fully custom views. |
| Animation drawn *before* the target activity starts | Bacon | **Yes** — up to the moment we call `startMainActivity`/`startActivity`. |
| The target app's starting window / splash (Android 12+ SplashScreen API) | Target app + system | **No.** The app decides its icon, background and exit animation. |
| The system app-open transition (scale-up / cross-fade / custom OEM shell transitions) | System WindowManager / OEM | **Only a hint.** `ActivityOptions.makeScaleUpAnimation` asks the system to scale the incoming window from a rectangle; One UI may treat it differently or ignore parts of it. |
| An extra window drawn above other apps during the launch | Bacon, if `SYSTEM_ALERT_WINDOW` is granted | **Yes** — a `TYPE_APPLICATION_OVERLAY` window can host our own view above the target app until we remove it. |
| Recents / QuickStep animation, notification shade, navigation bar, lockscreen | SystemUI / Launcher3-derived system launcher | **No.** |
| "Home Up", Task Changer and other Good Lock behaviours | Samsung system components | **No.** |

So a third-party launcher can never literally reproduce One UI Home's privileged launch transition. What it *can* do is own everything up to the hand-off, make the hand-off request precise (`makeScaleUpAnimation` from the icon's exact bounds), and — optionally — keep painting a transparent overlay above the opening app until the app's own window has drawn, then dissolve the overlay. That is the design space Bacon uses.

---

## 4. Bacon's translation of the idea

### 4.1 Architecture: one window, plain Canvas

- **No Compose, no AppCompat/Material.** The entire UI is custom `View` subclasses drawing with `Canvas`. The only dependencies are `androidx.recyclerview:recyclerview` (app drawer grid) and `androidx.profileinstaller` (baseline profile support). Debug APK ≈ 3.7 MB; signed, minified release APK ≈ 1.17 MB.
- **Two activities.** `HomeActivity` hosts a single `FrameLayout` with fixed z-order layers: `WallpaperView` → `HomeView` → `DrawerRootView` → `HudView` → `OnboardingView` → `BloomView`. `SettingsActivity` is a separate programmatic screen so Start/Back transitions are ordinary activity transitions and Home does not carry settings state.
- **Zero-allocation draw loops.** `HomeView` and `BloomView` preallocate their `Paint`s, `RectF`s, `Path`, `Matrix` and particle `FloatArray`s; `onDraw` only sets values and draws. `WallpaperView` is a single hardware-scaled bitmap draw with parallax translation.

### 4.2 The opening animation: `BloomView`

The same view class runs both inside the Home window (**One UI Bloom**) and inside an overlay window (**Cinematic overlay**). Timeline values are in milliseconds at the Smooth 1.0× preset before the system animator scale is applied:

| Phase | Time | What happens |
| --- | --- | --- |
| Lift | 0–90 ms | The app's icon springs up and grows over a dimmed Home; a soft halo appears behind it. |
| Delay | 20 ms | A beat so the lift is readable before the sheet appears. |
| Bloom | 260 ms | A colour-matched sheet grows from the icon's exact rectangle, its squircle corners relaxing as it approaches full screen, with a diagonal light sheen and a living squircle edge. |
| Trigger | at 245 ms (≈ 52 % of the expansion) | The real app is started with `LauncherApps.startMainActivity(component, user, screenRect, opts)` where `opts` carries a fast centred zoom-fade (`app_open_enter`) for the incoming window and a quick dissolve (`app_open_exit`) for the launcher. These plain window animations replace the legacy `makeScaleUpAnimation`, which stretched the window out of the icon's corner and could read as the app sliding in from a side. |
| Hold | 180 ms after trigger | The opaque sheet stays behind the starting app while it comes in, then dissolves in a 200 ms fade so the block never sits static and appears to slide away. If Home is pressed first, the sheet instead plays backwards into the icon (`closeOut`, 170 ms) and the pending launch is cancelled. A 900 ms safety net also fades it for targets that never pause Home (e.g. translucent activities). |
| Sheen & sparkles | during bloom | One linear-gradient band sweeps across; 10 deterministic specks drift out (disabled in Quick fade). |

The whole bloom is 370 ms at the Smooth 1.0× preset (about 274 ms at the default Snappy preset); Quick fade is ~230 ms and Cinematic ~455 ms before the speed factor.

- **One UI Bloom** (default) draws the sheet inside the Home window. It needs no permissions.
- **Cinematic overlay** creates a fresh `BloomView` in a `TYPE_APPLICATION_OVERLAY` window (`FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS | FLAG_HARDWARE_ACCELERATED`, translucent, cutout short-edges, `fitInsetsTypes = 0`). Because it is a separate window above the app, the sheet is still there while the target app's own splash screen starts. Once the bloom is fully expanded **and** Home has paused, the overlay fades out over 240 ms and is removed. If the permission is missing or `addView` throws, it falls back to One UI Bloom silently.
- **Quick fade** shortens the timeline and removes the particles for an understated lift-and-fade.
- **Speed presets** scale the whole timeline: Snappy 0.74×, Smooth 1.0×, Gentle 1.28×.
- **Reduced motion**: `Motion.scales()` reads `Settings.Global.ANIMATOR_DURATION_SCALE` and `TRANSITION_ANIMATION_SCALE` at launch time. If either is 0 (or animator scale < 0.05), the launcher calls the pre-launch action and starts the app immediately with no bloom and no scale-up, and Settings shows an accent-coloured notice. The system scale also multiplies non-zero bloom timelines.

Colour matching: the sheet gradient is derived from the app's accent colour (a brand table for common system/Samsung/Google apps, otherwise the dominant colour extracted from the icon bitmap), so the sheet looks like it belongs to the app being opened.

### 4.3 Doing without real-time blur

Void's signature is real-time Liquid Glass. Bacon replaces runtime blur with **pre-computation**:

- **Icons**: each icon is rendered once on a background thread into a 176 px bitmap: the raw icon is clipped by a superellipse squircle (exponent n = 4.6) with a soft shadow baked into a 220 px shadow-baked layer. Results are cached in an `LruCache` keyed by component; vector drawables and adaptive icons are rasterised at the right size. No `RenderEffect`, `BlurMaskFilter` or shader is used per frame. Missing icons get a letter placeholder that is replaced when the real icon arrives.
- **Drawer frost**: when a wallpaper loads, a downscaled copy is blurred once off the main thread and cached; `DrawerRootView.onDraw` simply centre-crops and draws that bitmap with a scrim tinted from the wallpaper's average colour and luminance. Opening the drawer is therefore a bitmap draw plus alpha/translation of the content, not a blur of the live screen.
- **One UI 9 layout cues**: the Home widgets (date/time card, month calendar) are Canvas-drawn translucent cards, the calendar is rebuilt once a minute rather than per frame, and the drawer search pill lives at the bottom of the sheet like the current One UI app drawer.
- **Drawer colours** (pill, text, scrim) switch on the wallpaper's `isLight`; Home's clock/label colours do the same.
- **Wallpapers** are static WebP files (5 bundled, ~0.8 MB total). Choosing a gallery image copies and downsamples it into `filesDir/custom_wallpaper.jpg`.

The trade-off is explicit: Bacon does not have live refraction or animated glass. It gets a similar sense of depth from frost, squircle geometry, layered shadows and the bloom animation, at a fraction of the GPU cost.

### 4.4 Motion system

- `Spring.kt` is a semi-implicit damped spring integrator. Page snapping (initial velocity taken from the gesture's `VelocityTracker`), the drawer sheet, icon press scale, toggles and the segmented-control thumb all run on it. The bloom launch itself uses a dedicated `Choreographer`-driven timeline with eased keyframes (`easeOutCubic` / `easeOutBack`).
- Paging is a single float `pageOffsetPx` consumed by `HomeView` (grid offset, page indicator, wallpaper parallax via `onPageScrolled`). A swipe's predicted position (`offset + velocity × 0.17 s`) chooses the target page.
- The drawer can be dragged from Home (swipe up anywhere; release threshold uses velocity and progress), dragged down to close when its list is at the top, and closes on Back.
- Home icons can be rearranged by long-pressing and dragging: within a page and between the Home grid and the dock. Dropping onto an occupied slot swaps the two apps, and the result is persisted in `Prefs`.
- Haptics (`CLOCK_TICK` / `VIRTUAL_KEY` / `LONG_PRESS`) are routed through `Motion.haptic()` and can be turned off.
- The **Performance HUD** is optional and off by default. It uses its own `Choreographer` callback, counts frames in 500 ms windows, and counts a frame as janky when the interval from the previous frame exceeds 1.6× the display refresh interval. It stops completely when disabled or detached.

### 4.5 Launcher behaviour details that affect perceived speed

- Apps are enumerated with `LauncherApps` on a single background executor; labels are delivered to the main thread first so the drawer appears populated, then icons stream in one by one (`onIconReady`) and invalidate only the affected items.
- Package add/remove/change broadcasts trigger a debounced reload and the layout is pruned without losing pinned apps.
- Launching from the drawer passes `onBeforeStart = { drawer.closeImmediately() }`: the drawer stays visible under the bloom during the lift and is snapped closed just before the activity starts, so there is no drawer-closing animation competing with the launch.
- The layout uses two independent lists, `dockKeys` (≤ 5) and `homeKeys` (≤ 32, 2 pages of 4×4). Defaults prefer Samsung packages (dialer, messages, browser, camera, gallery, settings, clock, calendar, calculator, files, store, YouTube, Gmail, Maps, contacts, music, notes, reminders) then Google equivalents then the rest alphabetically; Bacon excludes itself. `HomeLayout.prune` keeps stored order and removes uninstalled or duplicate entries within each list.
- Edge-to-edge: status/nav bar insets are applied in code; the system bar icon appearance follows the current wallpaper/theme. Predictive back (`OnBackInvokedDispatcher`) is registered on API 33+, with `onBackPressed` for API 26–32.

---

## 5. Galaxy A54 5G: expectations and how to verify

The Galaxy A54 5G (Exynos 1380: 4× Cortex-A78 2.4 GHz + 4× Cortex-A55 2.0 GHz; Mali-G68 MP5; 6.4″ 1080×2340 Super AMOLED at 120 Hz; 6/8 GB RAM; One UI on Android 13 and later) sits well above the budget tier, but it is still a mid-range SoC with a 120 Hz panel, so every millisecond per frame counts twice as much as on a 60 Hz phone (8.3 ms budget).

Design intent on that hardware:

- **Home paging/parallax** — one wallpaper bitmap draw with a translated destination rect, grid labels drawn with pre-measured `TextPaint`s, and a few cached icon bitmaps. Expected to be limited by GPU fill of icons/wallpaper, not by layout or allocation.
- **Drawer open/close** — a cached frost bitmap (downscaled, so cheap even at 1080p) + a `RecyclerView` of pre-rendered bitmaps; the spring loop writes translation/alpha on one child view. The blur work happens once when the wallpaper loads.
- **Bloom launch** — one view drawing a rounded-rect path, a linear-gradient sheen, the icon bitmap and a handful of circles over ~0.5 s. No shader compilation, no blur, no new bitmaps during the animation. The total launch time is dominated by the target app's cold start and system splash screen, which no launcher can shorten.
- **Cinematic overlay** — adds one hardware-accelerated window for roughly 0.6–0.9 s per launch; it is non-focusable and non-touchable. If a particular One UI build misbehaves with overlay windows during app transitions, switch to One UI Bloom in Settings → Motion.

How to verify on your own A54:

1. Install the release APK (see README) and set Bacon as the default Home app.
2. Open **Bacon settings → Motion → Performance HUD** and return Home. The pill reports the launcher's own `Choreographer` frame rate over 500 ms windows, e.g. `120 fps · 0 jank` at 120 Hz or `60 fps · 0 jank` at 60 Hz. Swipe pages, open/close the drawer and launch apps while watching it.
3. For system-side numbers, connect with `adb` and use `adb shell dumpsys gfxinfo com.bacon.launcher framestats` (or DevCheck / Game Booster's FPS overlay). Compare One UI Bloom, Quick fade and Cinematic.
4. Check **Settings → Motion** with system animation scales at 1× and with Developer options → "Remove animations" / "Animator duration scale: off" to confirm launches become instant.

**What was actually tested for this repository:** an Android 16 (API 36) `google_apis` x86_64 emulator (`murphy_test`), 1080×2340, 420 dpi, 60 Hz, 2 vCPU, SwiftShader software GPU. On that emulator the HUD reported `60 fps · 0 jank` on Home; all three launch styles, reduced motion, overlay permission handling, onboarding and settings flows were exercised without crashes in the crash log buffer. **A physical Galaxy A54 5G was not available**, so no real 120 Hz frame timings are claimed here. Software-rendered emulator numbers are evidence of correctness and of the absence of obvious jank, not of A54 performance.

---

## 6. Honest limits of the "One UI style" claim

- **Look**: Bacon borrows One UI's visual language — big left-aligned clock, squircle icons, rounded grouped cards with 26 dp corners and a 10 dp gap, accent-coloured section titles, pill toggles and segmented controls, bottom-sheet onboarding, frosted drawer and dock. It is inspired-by, not a pixel copy of One UI Home.
- **Motion**: One UI Home's app-opening motion, recents animation and "Home Up" tweaks are implemented privately by Samsung inside a privileged system launcher. A third-party launcher can only animate its own window, hint the system's scale-up transition, and optionally overlay a window with `SYSTEM_ALERT_WINDOW`. On some One UI versions the target app's splash screen icon/background will be visible under or after the overlay. That is the platform boundary, not a bug we can code around.
- **Scale**: Bacon deliberately has no widgets, folders, icon packs, news feed, or AI assistant. Its whole feature set is Home pages with drag-and-drop arrangement, dock, drawer, wallpapers, a small settings screen and the launch animation, so that it stays small and predictable on low-end hardware.

---

## 7. Sources

- Void Launcher GitHub repository: <https://github.com/Navoto01/VoidLauncher> — README sections *Liquid Glass Aesthetic & Real-Time Shaders*, *Monarch G2 Squircle Geometry*, *Fluid Spring Physics & Natural Motion*, *Performance & Device Optimization*, *Complete Settings Catalog*, *License & Rights* (accessed 21 December 2026).
- Void Launcher issue tracker (same repository): issues #4 (security alert allegation), #5, #6, #9, #16 (older-device crashes), #22 (settings-return crash), #19, #8/#11/#13 (icons/widgets), #7 (graphics quality / ads). Accessed 21 December 2026.
- Android platform references: `LauncherApps.startMainActivity`, `ActivityOptions.makeScaleUpAnimation`, `WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY`, `Settings.Global.ANIMATOR_DURATION_SCALE` / `TRANSITION_ANIMATION_SCALE`, Android 12+ SplashScreen API, Android 13+ predictive back (`OnBackInvokedDispatcher`).
- Galaxy A54 5G public specifications (Samsung): Exynos 1380, Mali-G68 MP5, 6.4″ 1080×2340 120 Hz Super AMOLED, 6/8 GB RAM.
