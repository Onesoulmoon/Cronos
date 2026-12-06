# First run: from zip to the app on your phone

Do these in order. Each step says how to tell it worked.

## 1. Android Studio and its JDK
- Install the latest Android Studio. It ships its own JDK (JetBrains Runtime), so you do NOT need to install Java yourself.
- File > Open > pick the folder that contains `settings.gradle.kts` (not a subfolder). Trust the project.
- Wait for the bottom bar to finish ("Gradle sync"). Worked when: a **Build** tab shows "BUILD SUCCESSFUL" or sync ends with no red errors.

If you see "no JDK" or the sync fails immediately:
- Settings (Ctrl+Alt+S) > Build, Execution, Deployment > Build Tools > Gradle > **Gradle JDK** > pick `jbr-17` / "Embedded JDK" (version 17 or newer).
  If the list is empty, choose "Download JDK..." and take version 17 (any vendor).
- Then File > Sync Project with Gradle Files.

## 2. Android SDK
- Tools > SDK Manager > SDK Platforms: tick **Android 15 (API 35)**. Apply. Android Studio normally offers this by itself during sync.
- If a message says `sdk.dir` is missing, accept the prompt to create `local.properties`.

## 3. Why there was no "app" run configuration
The run configuration only appears after a successful sync. No JDK or SDK means no sync means no "app" in the toolbar dropdown.
When sync works, a green **app** entry appears next to the device picker.

## 4. Phone
- Settings > About phone > tap Build number 7 times. Then Developer options > turn on **USB debugging**.
- Plug in the phone and accept the prompt on it. The phone name appears in the device picker.
- Press the green Run button.

## 5. If Android Studio offers to upgrade things
A popup may suggest updating the Android Gradle Plugin or Kotlin. Choose "Remind me later" for now. The versions in
`gradle/libs.versions.toml` are a known-good set. Upgrade only after everything builds.

## Common problems
| Message | Fix |
|---|---|
| `Unsupported class file major version` | Gradle JDK is too old or too new: set it to 17 (step 1) |
| `Could not find com.android.tools.build:gradle` | No internet or a proxy: check connection, then Sync again |
| `Toolchain ... requires JDK 17` and can't find one | Wait: the foojay plugin downloads JDK 17 automatically. Or install JDK 17 |
| `SDK location not found` | Step 2 |
| Red errors in `.kt` files after sync | That is the part I could not compile here. Paste the first error text |
