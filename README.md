# Kindle Turner

Turn pages in KOReader on a jailbroken Kindle with your phone's volume keys, or with a
cheap Bluetooth selfie remote. Works with the phone screen off.

- **Volume Down = Next page, Volume Up = Previous page** (changeable or swappable)
- The keys are taken over **only while "Reading" is on**, shown by a notification with
  **Prev / Next / Stop** buttons (also on the lock screen)
- **Stop**, swiping the notification away, or swiping the app out of Recents gives the
  keys straight back. Nothing keeps running.
- No accessibility service, no boot receiver, no libraries: only built-in Android classes.

---

## 1. Set up KOReader on the Kindle

1. Open KOReader, then **Tools (wrench) > More tools > KOReader HTTP inspector**.
2. Tap **Start HTTP server** (port 8080) and tick **Auto start HTTP server**.
3. Find the Kindle's IP: **Settings (gear) > Network > Network info**.
4. Check it from your phone's browser (same Wi-Fi):
   `http://<kindle-ip>:8080/koreader/event/GotoViewRel/1` should turn one page forward.

These are the endpoints the app uses (from KOReader's `httpinspector` plugin source):

| Action        | Request                                                 |
|---------------|---------------------------------------------------------|
| Next page     | `GET http://<ip>:8080/koreader/event/GotoViewRel/1`     |
| Previous page | `GET http://<ip>:8080/koreader/event/GotoViewRel/-1`    |
| Test (no page turn) | `GET http://<ip>:8080/koreader/`                  |

**Tip:** when the Kindle sleeps, its Wi-Fi goes off and pages can't turn. Raise
KOReader's auto-suspend / sleep timeout (gear menu > Device) for long reading sessions.
The app tells you when the Kindle isn't answering (two short buzzes by default).

---

## 2. Get the APK

### Option A: Android Studio (Windows)

1. Install Android Studio from developer.android.com/studio.
2. Unzip this project, then **File > Open** and pick the `KindleTurner` folder.
3. Wait for the Gradle sync to finish (first time downloads the Android SDK 35 and Gradle 8.14).
   If Studio offers to upgrade the Android Gradle Plugin, you can say yes or skip.
4. **Build > Build App Bundle(s) / APK(s) > Build APK(s)**.
5. Click **locate** in the popup. The file is
   `app\build\outputs\apk\debug\app-debug.apk`.

From a terminal instead (needs JDK 17+ and the Android SDK installed by Studio):

```bat
gradlew.bat assembleDebug
```

### Option B: let GitHub build it (no PC needed, works from the phone)

1. Create a new repo on GitHub and push this folder to it.
2. Open the repo's **Actions** tab. The **Build APK** workflow runs on every push.
3. When the run turns green, open the repo's **Releases > latest** and tap **KindleTurner.apk**.

---

## 3. Install on the phone

**Easiest:** copy `app-debug.apk` to the phone (Drive, Telegram "Saved messages", USB),
tap it in the Files app, allow **Install unknown apps** for that app when asked, then
tap **Install**. If Play Protect warns about an unknown developer, choose **Install anyway**.

**With a USB cable:** turn on **Developer options > USB debugging** on the phone, then

```bat
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

or press the green **Run** button in Android Studio with the phone plugged in.

> Debug APKs built on different computers (or different GitHub runs) are signed with
> different keys. If an update refuses to install, uninstall the old one first.

---

## 4. Use it

1. Open **Kindle Turner**, enter the Kindle IP (port 8080), tap **Test connection**.
2. Try **Prev page / Next page** to see the Kindle turn.
3. Tap **Start reading** and allow notifications (Android 13+).
4. **Press a volume key once with the screen on.** Auto mode uses this first press to
   confirm which method your phone needs (see below).
5. Turn the screen off and read. Tap **Stop** in the notification when done.

### Bluetooth selfie remote

Pair it in the phone's **Bluetooth** settings like any device, then use it while Reading is on.
Most cheap remotes send **Volume Up** only (the "iOS" button often sends Enter, which won't
work). With a one-button remote, set **Volume Up = Next page** in the app.
If the on-screen keyboard disappears while the remote is connected, turn on
**Settings > System > Keyboard > Physical keyboard > Show on-screen keyboard**.
Remotes that send media Next / Previous keys also work.

---

## 5. How the keys are caught (and why it can't get "stuck")

While Reading is on, the app runs a foreground service that owns a **MediaSession** in the
"playing" state. Android sends volume key presses to the active media session. There are
two ways to receive them:

| Method | What happens on a key press | Phones |
|---|---|---|
| **Remote volume** (clean) | The session says its volume is "remote" (like a Chromecast). Android calls the app instead of changing the phone's volume. | Android 8 to 11, Android 16+, and Android 12 to 15 phones that allow it |
| **Compatibility** | The app plays silence (no audio focus, your music keeps playing). The key changes the media volume by one step; the app notices, turns the page and puts the volume back. | Android 12 to 15 phones where Google turned remote volume off (e.g. Pixels) |

**Auto** (the default) reads the phone's system setting to pick one, and if a key press
still changes the media volume, it switches to Compatibility on the spot and remembers it.
**Let Auto re-test this phone** clears that memory.

When Reading stops, the session is released, the silent track stops, your media volume is
restored, and the keys work normally again. If the app is killed, Android drops the session
by itself. The key callback only queues a network request and returns at once, so a slow or
sleeping Kindle can never block the keys: requests time out after about 1.5 s and old
presses are skipped instead of piling up.

---

## 6. Troubleshooting

| Problem | Fix |
|---|---|
| "Can't connect - is KOReader open...?" | Start the HTTP server in KOReader (step 1). |
| "No answer - Kindle asleep or its Wi-Fi off?" | Wake the Kindle; raise its sleep timeout. |
| "Kindle not found on this Wi-Fi" | Check the IP; phone and Kindle must be on the same network (not guest Wi-Fi with client isolation). |
| Volume keys still change the volume | Set **Advanced** to **Compatibility (silent audio)** and Start again. |
| Works with screen on, not off | Set battery to **Unrestricted** (button in the app). Xiaomi/Oppo/Vivo: also allow Autostart. |
| A music app grabbed the keys | The most recently playing media session wins. Pause the other app, then Stop and Start reading. |

## Project layout

```
app/src/main/java/com/utkarsh/kindleturner/
  MainActivity.kt    settings screen, test buttons, Start/Stop
  ReadingService.kt  foreground service + MediaSession, catches the keys
  PageSender.kt      HTTP requests to KOReader (background thread, short timeouts)
  SilentAudio.kt     silent loop for Compatibility mode
  Prefs.kt           saved settings
  ReaderStatus.kt    status shared between service and screen
  Buzz.kt            vibration feedback
```

Min Android 8.0 (API 26), target Android 15 (API 35). Kotlin 2.1, Android Gradle Plugin 8.10, Gradle 8.14.
