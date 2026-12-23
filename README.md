# Bacon Launcher

<p align="center">
  <img src="docs/screenshots/icon.png" width="120" alt="Bacon icon">
</p>

**A lightweight, One UI-inspired Android home launcher with a bloom-out-of-the-icon app opening animation, built for smooth frames on the Galaxy A54 5G and other mid-range phones.**

Bacon is an original Kotlin app — no Compose, no AppCompat/Material, no network code, no ads, no analytics. The whole launcher is built from classic custom `View`s drawn on `Canvas`, with a single activity for Home and one for Settings. The signed release APK is about **1.2 MB**.

<p align="center">
  <img src="docs/screenshots/launch_bloom_strip.png" alt="One UI Bloom: the icon lifts, a colour-matched sheet blooms from its bounds, and Chrome scales up out of it">
</p>

## Why it feels fast

- **One UI Bloom** — tapping an icon lifts it, a gradient sheet grows out of the icon's exact bounds into a full-screen splash of the app's own accent colour, a sheen and a few specks drift across it, and then the real app is handed the stage with `LauncherApps.startMainActivity` plus fast centred zoom-fade window animations (no horizontal travel, so the app never appears to slide in from a side). The sheet is held until the app takes over (then dissolves in a quick fade), and if you press Home before the opening animation ends it plays backwards into the icon instead of finishing behind the app.
- **Cinematic overlay** — the same animation drawn in a non-touchable `TYPE_APPLICATION_OVERLAY` window so it can sit above the opening app's splash screen and fade away once the app is on screen. Optional; needs the "Appear on top" permission and falls back to One UI Bloom without it.
- **Quick fade** — a shorter, understated lift-and-fade for maximum speed.
- **Reduced motion respected** — if Android's animator or transition scale is `0` ("Remove animations"), Bacon skips the animation and launches instantly.
- **Everything expensive is pre-computed**: squircle icons with baked shadows are rendered once off the main thread and cached; the drawer frost is a pre-blurred bitmap; the Home screen is one `Canvas` with reused `Paint`s and a single page-offset float, so swiping only changes one number per frame.
- **Spring physics, not linear tweens** — page snaps carry gesture velocity, and the drawer, toggles, segmented controls and icon presses settle on damped springs; the bloom timeline runs off `Choreographer` with its own eased keyframes.

Read the full story, including what we learned from Void Launcher, in [docs/RESEARCH.md](docs/RESEARCH.md).

## Screenshots

| Home (Mint Breeze, light) | Home (Ocean Bloom, dark) | Home (custom gallery wallpaper) |
| --- | --- | --- |
| <img src="docs/screenshots/home_light.png" width="230"> | <img src="docs/screenshots/home_dark_ocean.png" width="230"> | <img src="docs/screenshots/home_custom_wallpaper.png" width="230"> |

| App drawer (light frost) | App drawer (dark frost) | Search with filtering |
| --- | --- | --- |
| <img src="docs/screenshots/drawer_light.png" width="230"> | <img src="docs/screenshots/drawer_dark.png" width="230"> | <img src="docs/screenshots/drawer_search.png" width="230"> |

| Settings — Motion (dark) | Cinematic overlay + "Appear on top" | Wallpaper picker with Gallery tile |
| --- | --- | --- |
| <img src="docs/screenshots/settings_motion_dark.png" width="230"> | <img src="docs/screenshots/settings_cinematic_dark.png" width="230"> | <img src="docs/screenshots/settings_wallpaper_gallery.png" width="230"> |

| Onboarding | System role prompt | "Appear on top" permission |
| --- | --- | --- |
| <img src="docs/screenshots/onboarding.png" width="230"> | <img src="docs/screenshots/role_dialog.png" width="230"> | <img src="docs/screenshots/overlay_permission.png" width="230"> |

<p align="center">
  <img src="docs/screenshots/launch_cinematic_strip.png" alt="Cinematic overlay: the bloom is drawn above the opening app, then the overlay fades as Chrome appears">
</p>

## Features

- **Home screen**: One UI 9-style glass widget cards at the top - a date/time card and a live month calendar with today highlighted - a 4×4 grid, up to 2 pages with a page indicator and velocity-aware spring paging, gentle wallpaper parallax, a search pill that opens the drawer with the keyboard ready, a frosted floating dock with up to 5 icons, optional icon labels, light/dark text that follows the wallpaper.
- **App drawer**: swipe up from anywhere on Home; frosted glass sheet over a pre-blurred copy of your wallpaper, 4-column grid of all apps, and - like One UI 9 - the search pill sits at the bottom above the navigation bar, with instant filtering (and web search when no app matches), long-press for App info / pin / unpin.
- **Default layout**: dock (Phone, Messages, Browser, Camera, Gallery) and one Home page filled with Samsung apps first (when present), then Google apps, then the rest alphabetically. Bacon never pins itself.
- **Pin / unpin**: long-press any app in the drawer to add it to Home; long-press a Home or dock icon to remove it or open App info; long-press empty Home space for Wallpaper & style, Launcher settings, or Reset Home layout.
- **Arrange by dragging**: long-press a Home or dock icon and drag it to reorder it on its page, move it between the Home grid and the dock, or swap it with another app. Releasing without moving opens the same long-press menu as before.
- **Wallpapers**: five bundled static WebP fluid wallpapers (Mint Breeze, Sakura Mist, Ocean Bloom, Ember Dusk, Graphite Flow) plus a Gallery tile that copies a picture you choose into the app's private storage.
- **Settings** (One UI grouped cards, programmatic views):
  - **Default Home app** status and shortcut to the system role prompt.
  - **Motion**: opening animation (One UI Bloom / Cinematic / Quick fade with a description), "Allow Appear on top" row when Cinematic is selected, animation speed (Snappy 0.74× / Smooth 1.0× / Gentle 1.28×), haptic feedback, Performance HUD, and a live reduced-motion notice.
  - **Style**: System / Light / Dark theme, show icon labels.
  - **Wallpaper** strip with selection ring and Gallery picker.
  - **Home layout**: Reset Home layout.
  - **About**.
- **Performance HUD** (optional, off by default): live `fps · jank` pill on Home measured from the launcher's own `Choreographer` callbacks in 500 ms windows; a frame counts as janky when it arrives more than 1.6× the display's refresh interval after the previous one.
- **No** internet permission, accounts, ads, analytics, background services, or wake locks.

## Install on your Galaxy A54 5G

The built, signed APK is at [`dist/Bacon-1.5-release.apk`](dist/Bacon-1.5-release.apk) (1.17 MB).

1. Copy `Bacon-1.5-release.apk` to the phone (USB, Quick Share, Drive, etc.).
2. Open it in **My Files** and allow "Install unknown apps" for My Files if One UI asks. Play Protect may show a warning because this is a self-signed build installed outside the Play Store; choose **Install anyway**.
3. Open **Bacon** from the app list. On the welcome sheet tap **Set Bacon as Home**, pick **Bacon**, then **Set as default**.
   - If you tapped **Not now**: **Settings → Apps → Choose default apps → Home app → Bacon**.
4. *(Optional)* For the Cinematic overlay: **Bacon settings → Motion → Cinematic → Allow "Appear on top"** and enable it. Without this permission Bacon automatically uses One UI Bloom.
5. Press the Home button/gesture. Long-press an app or empty space to arrange things.

**To go back to One UI Home:** Settings → Apps → Choose default apps → Home app → **One UI Home** (Bacon stays installed as a normal app).

### What differs from One UI Home

Bacon is a normal third-party launcher. It cannot take over Samsung's privileged system transitions, recents animation, or the opening animation of the target app's own splash screen — those belong to One UI Home/system. Bacon's bloom runs in its own window (or in an optional overlay window above the app) and hands over to the app with standard Android window animations. The result is a continuous-looking launch, but it is not a byte-for-byte copy of One UI Home's motion.

## Permission & privacy notes

| Permission | Why |
| --- | --- |
| `QUERY_ALL_PACKAGES` (+ `<queries>`) | Lets a launcher list every launchable app so the drawer is complete. |
| `SYSTEM_ALERT_WINDOW` (optional) | Only used to draw the Cinematic overlay during an app launch. If it is not granted, nothing uses it. |

- No `INTERNET` permission is declared and there is no networking code in the app.
- Wallpaper choices, layout, settings and a gallery image stay in the app's private storage on the device.
- The app target is API 36 (Android 16), minimum API 26 (Android 8.0). It was built and tested against an Android 16 emulator; see [Testing & limitations](#testing--limitations).

## Tips & gestures

| Gesture | Action |
| --- | --- |
| Swipe up on Home | Open the app drawer (interactive drag, release to snap) |
| Swipe left / right on Home | Move between Home pages (when you have more than 16 apps pinned) |
| Swipe down in the drawer (at the top) or press Back | Close the drawer |
| Tap the search pill on Home | Opens the drawer with the search field focused and the keyboard up |
| Tap the search field in the drawer | Filter apps as you type; press the keyboard's search key when no app matches to web-search the query |
| Long-press a Home/dock icon | App info · Remove from Home · Remove from dock |
| Long-press then drag a Home/dock icon | Reorder it, move it between Home and the dock, or swap two apps |
| Long-press empty Home space | Wallpaper & style · Launcher settings · Reset Home layout |
| Long-press an app in the drawer | App info · Add to Home / Remove from Home |
| Back | Dismisses onboarding, then the drawer; when Bacon is not the default Home it closes Bacon, and on Home as the default Home it does nothing |

The drawer's clear (`✕`) button empties the search field.

## Build from source

Requirements: JDK 17+ (JDK 21 used here), Android SDK with platform **android-36**, and Gradle 8.13 (a wrapper is included, so `./gradlew` works once `ANDROID_HOME` points at your SDK; `local.properties` with `sdk.dir=...` also works).

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export JAVA_HOME=/path/to/jdk-21      # only needed if java is not on PATH

# Debug build (3.7 MB) → app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleDebug

# Release build (minified + resource-shrunk; signed if keystore.properties exists) → app/build/outputs/apk/release/app-release.apk
./gradlew assembleRelease
```

- **Stack**: Kotlin 2.2.21, Android Gradle Plugin 8.13.2, Gradle 8.13, compileSdk/targetSdk 36, minSdk 26.
- **Dependencies**: only `androidx.recyclerview:recyclerview:1.4.0` and `androidx.profileinstaller:profileinstaller:1.4.1`.
- **Assets** are generated by scripts in `tools/`: `tools/generate_wallpapers.py` (the 5 WebP wallpapers, ~0.8 MB total) and `tools/icon.svg` (launcher icon).
- **Signing**: signing is local-only and optional. `app/build.gradle.kts` looks for `keystore.properties` in the project root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Signing keys and that file are git-ignored and are **not** part of this repository; without them `./gradlew assembleRelease` still builds a minified, resource-shrunk but unsigned APK. The prebuilt `dist/` APK was signed with the author's local dev key (also not in the repository), so it installs directly. **Create your own keystore before distributing your own builds:**

```bash
keytool -genkeypair -v -keystore keystore/my-release.jks -alias bacon \
  -keyalg RSA -keysize 4096 -validity 10000
cat > keystore.properties <<'EOF'
storeFile=keystore/my-release.jks
storePassword=your-password
keyAlias=bacon
keyPassword=your-password
EOF
```

## Project structure

```
app/src/main/java/com/bacon/launcher/
├── HomeActivity.kt          Home host: z-order layers, insets, app loading, onboarding, back
├── SettingsActivity.kt      Programmatic One UI grouped-card settings, theme rebuild, SAF picker
├── LaunchController.kt      All launches: Bloom in-activity, Cinematic overlay, Quick fade, reduced motion
├── Prefs.kt                 SharedPreferences wrapper for every setting
├── model/
│   ├── AppEntry.kt          Launchable app record
│   ├── AppRepository.kt     LauncherApps enumeration + background icon thread
│   ├── HomeLayout.kt        Default dock/Home ordering, pruning, grid constants
│   ├── IconCache.kt         Squircle render + shadow bake + memory cache
│   └── WallpaperStore.kt    Asset/custom wallpaper decoding + cached drawer frost
└── ui/
    ├── HomeView.kt          Canvas Home: clock, 4×4 grid, dock, paging, gestures
    ├── WallpaperView.kt     Static wallpaper layer + parallax
    ├── DrawerRootView.kt    Frosted drawer sheet, search, footer rows, drag to close
    ├── AppsAdapter.kt       RecyclerView grid adapter
    ├── BloomView.kt         The opening animation engine (lift → bloom → sheen → hold/fade)
    ├── MenuPopup.kt         One UI-style long-press popup menu
    ├── OnboardingView.kt    First-run bottom sheet
    ├── HudView.kt           Optional fps/jank pill
    ├── SegmentedControlView.kt / ToggleView.kt   Hand-drawn settings controls
    ├── Spring.kt            Damped spring integrator
    ├── Motion.kt            System animation scales, speed presets, haptics
    ├── ColorUtil.kt / IconArt.kt / Ui.kt   Palette, squircle math, drawing helpers
    └── ...                  (resources: themes, anim transitions, vector icons)
docs/
├── RESEARCH.md              Void Launcher research, platform limits, performance notes
└── screenshots/             Screenshots used in this README
dist/Bacon-1.5-release.apk Signed, minified release APK
tools/                       Wallpaper generator + icon SVG
keystore/, keystore.properties   Local signing key + passwords (git-ignored, not in the repo)
```

## Testing & limitations

Everything below was verified on an **Android 16 (API 36) x86_64 emulator** (`1080×2340`, 420 dpi, SwiftShader software GPU, 60 Hz, 2 vCPU). **No physical Galaxy A54 5G was connected for these tests**, so 120 Hz frame timings on the A54 are a design target, not a measured result.

Verified end-to-end on the emulator (debug build, and the release APK installed and smoke-tested):

- First-run onboarding: shown when Bacon is not the default Home; **Set Bacon as Home** opens the system role picker, grants the role and shows the confirmation toast; **Not now** dismisses it without changing the role.
- Home on light (Mint Breeze) and dark (Ocean Bloom) wallpapers, with status-bar icon tinting and wallpaper-aware text colour.
- Drawer open/close, filtering (`chr` → Chrome), empty state and web search (`ACTION_WEB_SEARCH`) with the drawer closing behind the search app.
- One UI Bloom from Home and from the drawer (icon lift → gradient sheet → fast zoom-fade hand-off).
- Cinematic overlay with `SYSTEM_ALERT_WINDOW` granted (`appops set com.bacon.launcher SYSTEM_ALERT_WINDOW allow`), fading above Chrome's splash; falls back to One UI Bloom when not granted.
- Quick fade launch.
- Reduced motion: with global `animator_duration_scale 0` and `transition_animation_scale 0`, the Settings footnote switches to the "launches instantly" message and taps launch the app directly with no bloom window.
- Settings: overlay permission row opens the system screen and updates to "“Appear on top” is allowed" on return; Performance HUD toggle shows a live `60 fps · 0 jank` pill on Home; labels toggle hides/shows icon labels; theme switch preserves scroll; Reset Home layout restores the default 15-app Home and default 5-icon dock; Gallery wallpaper picker (`ACTION_OPEN_DOCUMENT`) copies an image and applies it with white text.
- Long-press menus on Home icons, the dock, drawer apps and empty Home space; pin/unpin with toasts; drag-and-drop reordering on Home and in the dock (verified with `input draganddrop`).
- Two-page Home with page indicator and parallax (tested with a hand-edited layout).

Known limitations:

- Fixed 4×4 grid, max 2 Home pages (32 pinned apps), portrait only; no widgets, folders or icon packs. Icons can be reordered by dragging, and apps pinned/unpinned from the drawer.
- There is no weather, calendar widget, or lock-screen replacement.
- App search matches labels only (case-insensitive substring), not fuzzy matching or pinyin.
- The launcher's own window cannot control the target app's SplashScreen or Samsung's system transitions; see [docs/RESEARCH.md](docs/RESEARCH.md).
- The Performance HUD measures the launcher's own frame callbacks, not the target app or the display compositor.

## Credits

Bacon is an original implementation. The public research on Void Launcher (Navoto01 / AnonLab) that informed the motion design is summarised in [docs/RESEARCH.md](docs/RESEARCH.md); no Void Launcher code or assets were used or decompiled.
