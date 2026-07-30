# Omnipost — Android

Jetpack Compose app targeting the backend in `../backend`.

## Before it will build

1. **Install Android Studio** — <https://developer.android.com/studio>. It bundles the
   SDK, emulator, and a compatible JDK. (A system JDK alone is not enough, and JDK 25
   is newer than the Android Gradle Plugin supports — use the one Studio bundles.)

2. **Add `google-services.json`.** The `com.google.gms.google-services` plugin fails
   the build without it, so this is a hard prerequisite, not a runtime one:
   - Firebase console → your project → Add app → Android
   - Package name: `com.omnipost.app`
   - Download `google-services.json` → drop it in `android/app/`

3. **Enable Anonymous auth** in Firebase console → Authentication → Sign-in method.
   `OmnipostRepository.ensureSignedIn()` uses it so the first run needs no signup.

Then: open the `android/` folder in Android Studio, let it sync, and Run. Android
Studio may prompt to upgrade AGP/Kotlin — accepting is fine.

## What works today

- Dashboard with per-platform tiles, a **Scheduled** queue, and a **History** list,
  all driven by live Firestore snapshot listeners — a post's status updates on
  screen as the backend publishes it.
- **Cancel** on any scheduled post, calling the `cancelPost` callable.
- New-post flow: pick a video, write title/caption/hashtags, choose platforms,
  upload with progress, call `schedulePost`.

## What is stubbed, and honestly so

- **Platform tiles show "No data yet"** instead of numbers. Nothing ingests analytics
  yet, so any figure would be invented. Wire to real insights before shipping.
- **Connect-platforms screen says "Not built yet."** The OAuth flows don't exist on
  the backend, so there is nothing to connect. Until then the account list is empty
  and no post can actually be scheduled end to end.
- **Scheduling uses -1h/+1h/+1d buttons**, not a real picker. Swap in Material3's
  `DatePicker`/`TimePicker` dialogs.
- **No recording or editing.** Media3 Transformer and ExoPlayer are on the dependency
  list for that work but nothing uses them yet — the flow is import-only.
- No subscription/paywall, no ads, no Singular.

## Structure

```
app/src/main/java/com/omnipost/app/
  OmnipostApp.kt            Application; holds the single repository
  MainActivity.kt           sets up theme + nav
  data/
    model/Models.kt         Firestore document shapes
    OmnipostRepository.kt   snapshot listeners in, callables out
  ui/
    OmnipostNavHost.kt      routes
    dashboard/              DashboardScreen + ViewModel
    newpost/                NewPostScreen + ViewModel
    components/             PostQueueCard
    theme/                  Material 3 theme, platform accent colors
```

Reads come from Firestore listeners; **all writes go through Cloud Functions
callables**, because security rules deny client writes to posts — a post document
and its Cloud Task have to be created together or not at all.

## Not verified

None of this has been compiled. There's no Android SDK on the machine it was
written on, so treat the first Gradle sync as the real test — expect to fix a
version or an import.
