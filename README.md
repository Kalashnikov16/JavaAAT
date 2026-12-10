# FloodSense Desktop (Java)

A Java desktop edition of the FloodSense web app (the Next.js + Express project in `FloodSense2`). It keeps the same nine
screens, the same look (Tailwind colours, cards, sidebar, light/dark themes, English/Kannada/Hindi)
and the same behaviour, but runs as one native macOS app with the backend built in.

```
┌──────────────── FloodSense.app (one Java process) ─────────────────┐
│  Swing UI (com.floodsense.ui)  ── HTTP + JSON ──▶  REST API         │
│  pages, map, dialogs              127.0.0.1:5057   (com.floodsense. │
│  background calls via Api.async                    server)          │
│                                                    │                │
│                                     JSON file DB ◀─┘                │
│        ~/Library/Application Support/FloodSense/floodsense-db.json  │
└─────────────────────────────────────────────────────────────────────┘
        Open-Meteo weather · OSM tiles · OSRM routes · Nominatim search
```

* **Zero dependencies.** Plain JDK 21: Swing for the UI, `java.net.http` for HTTP calls,
  `com.sun.net.httpserver` for the REST API. No Maven, Gradle or downloads.
* **Same API as the Node backend.** `/api/auth/*`, `/api/areas/*`, `/api/reports/*`, `/api/hazards`,
  `/api/ai/*`, `/api/community-reports`, `/api/rewards`, `/api/alerts/*`. Passwords use PBKDF2,
  session tokens are stored hashed, and requests are rate-limited. The Socket.IO alert stream is
  replaced by polling `/api/alerts/events`.
* **Shared logic ported 1:1.** Risk scoring, scenarios, the demo route graph, the flood-aware
  navigator (OSRM alternatives, detours, depth estimates, reroute offers), weather alert rules,
  rule-based report checks and rewards tiers.

## Run it

Requires JDK 21 or newer (`java -version`). On Apple Silicon use an arm64 JDK.

```bash
./run.sh
```

`run.sh` builds `dist/FloodSense.jar` the first time (and after source changes), then starts the app.
Other options:

```bash
./run.sh --page Navigator
```

```bash
DATA_MODE=synthetic ./run.sh
```

```bash
java -jar dist/FloodSense.jar --server
```

* `--page <name>` opens a page first (any sidebar name, e.g. `"Community reports"`).
* `DATA_MODE=synthetic` turns on sample street data and the reviewer's *Simulate cloudburst* button,
  like the web backend's synthetic mode.
* `--server` runs only the REST API on `http://127.0.0.1:5057/api` (handy for testing with `curl`).

## Make a Mac app

```bash
./package-mac.sh
```

This creates `dist/FloodSense.app` with its own trimmed Java runtime (about 80 MB), so it runs
without a separate Java install; drag it to Applications. `./package-mac.sh --dmg` also builds a
disk image. The app is not code-signed, so the first launch needs right-click → **Open**.

## Accounts and moderation

My neighbourhood uses accounts, like the web app. Create one with **Report a condition → New
contributor? Create an account** (passwords need 12+ characters).

A local test reviewer account is created on first start with a randomly generated password. Its
login is saved to `~/Library/Application Support/FloodSense/reviewer-login.txt` (readable only by
your user; delete the file and restart to get a new password). Sign in with it to see **Review pending reports**,
confirm or reject reports (confirming awards points on the Rewards page) and send test alerts.

To make another account a reviewer (the desktop version of `npm run admin -- email`), quit the app and run:

```bash
java -jar dist/FloodSense.jar --promote you@example.com
```

## Where data lives

| What | Where |
| --- | --- |
| Accounts, reports, rewards, alert settings | `~/Library/Application Support/FloodSense/floodsense-db.json` |
| Generated test reviewer login | `~/Library/Application Support/FloodSense/reviewer-login.txt` |
| Map tile cache (14 days) | `~/Library/Caches/FloodSense/tiles` |
| Theme, language, banner and intro choices | Java preferences node `floodsense-desktop` |

Delete the JSON file to start over with a fresh seed.

## Differences from the web app

* Weather alerts can post macOS notifications (bell menu → desktop alerts) instead of browser notifications.
* No GPS on a Mac: **Use my location** and real-GPS navigation explain this; **Simulate drive** works.
* Helpline buttons copy the number (desktops cannot dial `tel:` links).
* No Gemini key is configured: report checks are rule-based (labelled as such) and *Suggest category*
  uses local keyword rules. No emails are sent (the alert settings say so).
* Photos are chosen with the macOS file picker and resized to 640 px JPEG before upload, as in the browser.

## Project layout

```
src/main/java/com/floodsense/
  App.java            starts the API, then the window
  core/               shared logic: Demo (zones, scores, routes), Weather, Nav (navigator), Places, Checks, Json, Net
  server/             ApiServer (REST routes), Database (JSON file store), Seed, Rewards
  ui/                 Shell (sidebar, header, banners, modals, toasts), Ui (component kit), MapView (OSM map),
                      Theme, Icons (Lucide SVGs), T (translations), Store (app state) and one class per page
src/main/resources/com/floodsense/
  icons.json, i18n/, data/ (BBMP layers), fonts/ (optional)
tools/extract-assets.mjs   re-exports icons, translations and BBMP data from the web app (FLOODSENSE_WEB=path)
```

### Developer snapshot hook

For side-by-side comparison with the web app, the app can render pages to PNG and exit:

```bash
java -Dfloodsense.snap=/tmp/snaps -Dfloodsense.pages="Overview,Navigator" -Dfloodsense.theme=light -jar dist/FloodSense.jar
```

Optional: `-Dfloodsense.scroll=800`, `-Dfloodsense.delay=7000`, `-Dfloodsense.open=report|intro|auth`,
`-Dfloodsense.navfind=true` (plan the default Navigator route), `-Dfloodsense.login=true` (sign in as the test reviewer, using reviewer-login.txt).
