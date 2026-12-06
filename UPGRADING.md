# Upgrading from the previous zip

Extract this zip into a NEW folder and open that one. Do not extract it over your old project: four files from the first
version (`GamesScreen.kt`, `InfoScreen.kt`, `LogScreen.kt`, `Theme.kt`) no longer exist, and leftovers would clash with the new code.
If you do keep the old folder, delete those four files in `app/src/main/kotlin/com/chronos/` and the `.kotlin` folder.

Your phone data (library, sessions, settings) lives on the phone and is kept when you reinstall over the old app.
Games and sessions saved by the previous version load fine; new fields start empty.

## 0.3 to 0.4
Settings migrate automatically: an old preset or custom hue becomes your accent color. Old sessions keep working; the new rating rules apply to them straight away
(a game with fewer than 3 usable sessions now shows NOT ENOUGH DATA until it has more).
Not compiled here: the Compose screens (this version was written without an Android SDK). Open it in Android Studio, sync, and fix any import the IDE flags.
The core module (ratings, sessions, palette generator, settings) compiles and passes 72 JVM tests.
