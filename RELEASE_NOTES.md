## [⬇️ Download KindleTurner.apk]({{REPO_URL}}/releases/latest/download/KindleTurner.apk)

Turn pages in **KOReader** on a jailbroken Kindle using your phone's **volume keys** (works with the screen off).

**Volume Down = next page · Volume Up = previous page** (you can swap them in the app)

---

## 1. Download and install the app

1. Tap **Download KindleTurner.apk** at the top of this page.
2. Open it from **Files → Downloads** and tap **Install**.
3. If asked, allow **Install unknown apps** for your browser or Files app.
4. If Play Protect warns, tap **More details → Install anyway**.

Needs **Android 8.0 or newer**.

> Download stuck at 100%? Check **Files → Downloads** (it's usually already there) and your notifications for a "Download anyway" prompt.

## 2. Set up KOReader on the Kindle (one time)

You need a **jailbroken Kindle with KUAL and KOReader** installed.

1. Open **KOReader** from **KUAL**.
2. Go to **Tools (wrench) → More tools → KOReader HTTP inspector**.
3. Tap **Start HTTP server** (it runs on port **8080**).
4. Tick **Auto start HTTP server** so it starts every time.

> Can't find HTTP inspector? Go to **Tools → More tools → Plugin management**, tick **HTTP inspector**, then restart KOReader.

## 3. Find the Kindle's IP address

1. Connect the Kindle and the phone to the **same Wi-Fi** (or connect the Kindle to the phone's **hotspot**).
2. On the Kindle: **Settings (gear) → Network → Network info**.
3. Note the IP address (for example `192.168.1.42`).

## 4. Connect and read

1. Open **Kindle Turner**, enter the Kindle's **IP** and port **8080**.
2. Tap **Test connection**, then **Next page**. The Kindle should turn a page.
3. Tap **Start reading** and allow notifications.
4. Press a volume key once with the screen on, then turn the screen off and read.
5. Tap **Stop** in the notification when you're done. The volume keys go back to normal.

Page turns only work while a book is open in KOReader and the Kindle is awake.

## Not working?

- **Can't connect:** check the HTTP server is started, the IP is right and the Kindle is awake. College, hostel or office Wi-Fi often blocks this, so use the phone's hotspot instead.
- **Stops working with the screen off:** in the app, tap **Battery settings** and set it to **Unrestricted**.
- **Volume keys change the volume instead of the page:** in the app, set **Advanced** to **Compatibility (silent audio)**, then Stop and Start reading again.
- **Phone vibrates on every press:** two buzzes mean the Kindle didn't get the page. You can turn both buzzes off in the app's **Keys** section.

## Suggest a feature or report a problem

- 💡 [Suggest a feature]({{REPO_URL}}/issues/new?template=feature_request.yml)
- 🐞 [Report a problem]({{REPO_URL}}/issues/new?template=bug_report.yml)

(Needs a free GitHub account.)
