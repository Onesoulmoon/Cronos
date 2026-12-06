# CRONOS

Your Android. Your games. One console. A landscape-first console launcher for Android that knows your games, how long you play them,
and how they behave on your phone. Everything stays on the device: no account, no internet needed.

See FIRST_RUN.md for Android Studio, JDK and phone setup. The Gradle wrapper is included.

## What is in this version
**Home**: the selected game fills the screen (wide artwork, tinted by its own colors), with title, genre, developer, description, time played, last played,
sessions, demand badge, PLAY / DETAILS, a quick-info panel (each line can be switched off) and a focus-scaling carousel.
**Library**: filters plus **your own collections** (create, rename, delete, choose games; games can also be added from their page).
**Game page**: Overview, Performance, Activity, Customize (cover, **find artwork online**, collections, details, status, rating), Options.
**Live**: Poweramp-style gradient knobs for CPU, Memory, Thermal, Battery, Device and FPS / Display, each labelled MEASURED / ESTIMATED / UNAVAILABLE.
**Stats**: totals, streaks, charts, heatmap, demand ranking and a six-axis **gaming profile** radar (stability, thermals, memory, endurance, sustained, consistency).
**Settings** (tabs): Performance tier, Look (theme, custom accent color, transparency, dimming, blur, corner radius, card size, spacing, interface scale,
font, icon style, navigation placement, home panel lines, animation speed, ambient motion), Wallpaper (game art, gradient, image, **video**),
Music (**your own tracks as background music**), Controller, Data (usage access, online artwork).

## What changed in 0.4
- **Sessions**: a recording ends by itself when the game closes (exactly, with usage access; without it, when CRONOS comes back to the front and stays there for 12 s).
  Starting another game finishes the old recording. The notification has a Stop button. A launch under 30 s is discarded.
- **Ratings need evidence**: a game gets a demand label only after 3 sessions and 60 min of play with sensor data, using typical (median) use separately from peaks;
  a peak counts only when it recurs; EXTREME needs medium confidence. Every label shows its confidence. The phone profile shows "NOT ENOUGH DATA YET" until the same evidence exists,
  never penalises missing data, and describes load on the phone ("comfortable" to "demanding"), never the player. The optional activity score (Settings > Look) only describes how often you play.
- **Look**: no fixed presets. Pick Manual (one accent builds the whole palette, or override gradient, background and panels), Artwork, Ambient or Neutral, globally or per game with a preview before applying.
- **Background**: game artwork (cinematic, blurred), ambient glow, solid, gradient, image, video. Separate blur, opacity and dim controls, optional parallax, reduced motion, battery-aware video.
- **Gauges and charts**: gradient-only gauges; smooth multi-color lines, bars and heatmap with numeric readouts, tap-to-inspect and spoken summaries.
- **Profile**: picture and name in the top bar, a profile page, the new logo (launcher icon incl. themed icon, splash, profile, Settings).
- **Motion**: tab slides, shared-element cover transition into a game page, animated charts and palette changes, haptics; all off with Reduce motion.
- Small explanatory text is gone: tap a metric to see where it comes from.

## Controllers
Button hints (select, back, tab buttons) are hidden until a controller is connected. When one connects, CRONOS detects the family from its USB ids and name and
shows that controller's buttons in their colors: Xbox A/B in green/red with LB/RB, PlayStation cross/circle with L1/R1, Nintendo A/B with L/R (Nintendo's confirm
button is the east button, handled automatically). Settings > Controller can force a type, swap select and back, turn left-stick navigation on or off,
and keep the hints visible. L1/R1 (LB/RB) switch tabs; the left stick moves focus.

## Online artwork (optional)
Off by default. When you turn it on, CRONOS asks Steam's public store pages for a title and downloads the portrait cover, wide background, developer, genre and
description. Only the game's name is sent. It is an unofficial use of public pages and may stop working; it was written against the documented shapes of those
replies and tested on sample data, not against the live service. Games with a clear single match can be filled automatically; uncertain ones are left for you to pick.

## Video wallpaper and music
Video: up to 300 MB, muted, looping. Plays only on the PREMIUM tier, only while CRONOS is visible, and pauses on low battery; otherwise a still frame is shown.
Music: your imported tracks play only while CRONOS is on screen and no game is recording, stop when a game starts, and never start if another app is already playing audio.

## How play time is tracked
- Start a game from CRONOS: the session is timed and sensors are recorded (battery, temperatures, load, memory, thermal events) while a light foreground service runs.
- With **usage access** (Settings > Play time tracking): CRONOS also learns about games you open elsewhere, and closes a recording when the game has been closed for 3 minutes.
  Android keeps only a few days of this history, so older play cannot be recovered. Missing time can be added by hand.
- Sessions without sensor data show no telemetry; they count for play time only. Sensor-based stats use only sessions that have it.

## Adaptive performance
AUTO picks a tier from the phone's memory and steps down one level while the phone is hot. Premium: blur, full animation, 1 s sensor updates.
Balanced: no blur, lighter animation, 2 s. Lite: no blur or animation, 5 s, smaller artwork. With a game in front, CRONOS samples every 5 s at most and
does not render anything (the launcher is not visible).

## Controller and touch
D-pad moves focus; A confirms; B goes back; L1 / R1 switch tabs. Touch works everywhere. Landscape only.

## Honest limits
- GPU load, per-game FPS and frame time are not available to normal apps. CRONOS shows UNAVAILABLE with the reason and never invents them.
- CPU load and many temperature sensors are blocked on most current phones for normal apps; Android's thermal status and forecast, battery data and memory always work.
- Memory figures are for the whole phone. Android does not expose another app's memory.
- Blur needs Android 12 or newer. Install size needs usage access.
- Profiles tune alert levels and advice. They cannot force clocks.

## Not in this version
Backup and restore, import from files, wishlist, achievements, overlay HUD, Shizuku (its thermal-output parser is ready and tested), per-game FPS.

## Verified vs not
Verified on a JVM (58 tests): thermal analysis, sessions, statistics, demand index (memory alone can no longer mark a game demanding), the gaming profile scores,
collections, controller detection and button skins, stick navigation, Steam reply parsing and title matching, settings, storage.
The non-UI Android code (sensors, runtime, service, art and media storage, scanner, usage access, artwork download, controller monitor, music player,
video view) compiles against the real Android API. **Not verified:** the Compose screens on a device, the live Steam endpoints, real controllers, video and music playback.
