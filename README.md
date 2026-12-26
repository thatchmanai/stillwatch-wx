# Stillwatch WX

[![Get it on OpenPortal](https://openportal.cc/openportal-badge.svg)](https://openportal.cc/apps/dev.portal.weather)

A weather clock for the **Meta Portal (Gen 1, 2018, "aloha")** and
**Portal Mini ("omni")** — the smart displays Meta left behind. Stillwatch
WX turns one into a quiet, always-on weather station: a big readable
clock, current conditions, the next hours, a 7-day outlook, animated
radar, and severe-weather alerting (best-effort — see Known
limitations), all in a single framework-only
Android app with no Google services.

**No account, no ads, no analytics, no server. Stillwatch watches the
weather, not you.**

![Day face](screenshots/day-face.png)

| Day face | Night face | Radar |
| --- | --- | --- |
| ![Day](screenshots/day-face.png) | ![Night](screenshots/night-face.png) | ![Radar](screenshots/radar.png) |

## Features

- **Clock + conditions face** — time, current temperature, feels-like,
  humidity, wind with compass direction and gusts, and a 3-hour pressure
  trend arrow, over a weather-matched background photo.
- **Next hours strip** — hourly temperatures, sky, and precipitation
  chance, with a **real moon**: phase-accurate shading and a disc size
  driven by the moon's actual angular diameter that night (a perigee
  full moon renders visibly larger than an apogee one).
- **7-day forecast** — highs, lows, sky, and precipitation chance.
- **Animated radar** — RainViewer precipitation radar (last 6 frames)
  over Dark, Color, or Satellite basemaps, in the same panel slot as the
  hourly strip; two-finger swipe turns the page, pinch zooms, drag pans.
- **Severe weather alerts, twice over** — National Weather Service alerts
  (api.weather.gov) merged with FEMA's IPAWS-OPEN EAS feed, deduplicated,
  shown as a colored banner (Warning / Watch / Advisory) with tap-for-detail.
- **Alert tone** — severe warnings sound a tone (armed/disarmed from the
  7-DAY header chip or Settings). Choose the classic 1050 Hz weather-radio
  tone or Stutter, a two-tone pattern chopped into short bursts. Only
  warnings rated Severe or Extreme sound, once per alert. Fresh installs
  default to the classic tone; Stutter is opt-in. Warnings already in
  progress when
  the app first polls — at setup, or after a location change — are
  baselined silently: they appear as banners without sounding.
- **Night face** — a dim, minimal clock from 10 PM to 7 AM. A severe,
  tone-worthy alert takes the whole screen over in red until you tap to
  acknowledge it.
- **Conditions board** — a second page behind the clock: feels-like,
  humidity, wind, gusts, UV now, pressure with trend, dew point,
  visibility.
- **Two forecast sources** — Open-Meteo is primary; the National Weather
  Service gridpoint forecast is fetched alongside. If Open-Meteo fails,
  the face renders from NWS (details NWS doesn't publish, like UV and air
  quality, hide rather than fake). If the two materially disagree on a
  high (5°F+) or rain chance (30+ points), a small note on the face says
  so, naming both values. Settings can force Auto, Open-Meteo only, or
  NWS only.
- **Plain-language touches** — a freeze notice the night before a freeze
  ("Freeze tonight · low 31°"), and a rain sentence when rain is likely
  ("Rain starts around 4 PM, ends by 7 PM"; snow wording when it's snow).
- **Honest staleness** — the footer shows when the data was last updated;
  past 30 minutes it turns amber, past 2 hours it reads STALE in red.
  Last-good data is cached across restarts and outages.
- **Designed failure states** — the app knows the difference between no
  Wi-Fi, Wi-Fi without internet, and a weather service being down, and
  says which one it is. With no data at all it shows the clock and one
  plain sentence instead of placeholder dashes. A dead alert feed reads
  ALERTS UNREACHABLE (never a silent "all clear"), a half-dead one reads
  PARTIAL, and an alert that expires while its feed is down is marked
  UNVERIFIED. The radar likewise labels stale frames and missing layers
  instead of presenting an empty map as live weather. Fields a
  source doesn't publish are shown as absent rather than invented,
  with two disclosed exceptions in NWS-source mode: a missing day's
  high borrows the next day's, and a missing sky code shows as
  partly cloudy.
- **Recent alerts** — Settings keeps the last 20 alerts seen, with source
  (NWS or IPAWS) and whether the tone sounded: the "while you were out"
  record. The Settings page shows the latest three, with a count of
  the earlier ones.
- **Optional details** — narrative summary, sunrise/sunset, wind direction
  and gusts, UV max, precipitation amounts, air quality, the radar page,
  and the conditions board, each behind its own toggle, all off by
  default.
- **Units, US or Metric** — Fahrenheit, mph, and inHg, or Celsius, km/h,
  and hPa, with the freeze threshold carried along. The default follows
  your location's country; change it any time in Settings.
- **Opposite Skies** — in winter, dreary daytime weather shows a warm
  beach photo instead of a photo of the gloom. See the section below.
- **Settings that explain themselves** — tap the **?** on a Settings card
  for a one-or-two-sentence definition of what that setting does.
- **Sound-state honesty** — the alerts card shows "Sound: on", or, when
  the alarm stream is muted, at zero volume, or blocked by Do Not
  Disturb, "SOUND: OFF — YOU WON'T HEAR ALERTS" with the cause. A live
  alert banner carries a "(sound off)" note in that state.

**Forecasts: worldwide · Alerts: US only · Setup: 5-digit postal code**

Forecasts come from Open-Meteo and work anywhere it resolves. Alerts are
US only (NWS + IPAWS cover the United States), and location setup takes a
5-digit postal code: Open-Meteo resolves it with its real country, so a
non-US postal code sets a non-US location (the fallback lookup,
Zippopotam.us, covers the US only). If your resolved location is outside
the US, the alert settings are replaced by one line — "Weather alerts are available for US
locations" — and return on their own if the location changes back to a US
one.

## Opposite Skies

The background photo normally mirrors the weather outside. From November
through February, Opposite Skies is on by default (until you change it in
Settings). When it is on and the local weather turns dreary — cloudy, fog,
drizzle, rain, or snow — between 7 AM and 7 PM local time, the backdrop
stops mirroring the gloom and shows a warm, sunny beach instead. Two
beach photos alternate by day. Sunny weather is left alone, nights are
left alone, and holiday photos still take priority. Thunderstorms are
deliberately not on the dreary list — a storm keeps its storm photo. The
Settings toggle is stateful: it reads ON — ACTIVE NOW while the warm
scene is on screen.

## Install (sideload)

Stillwatch WX is distributed as a signed APK on the GitHub Releases page — there is no Play Store listing (the Portal has no Google services).

The short version: enable ADB on the Portal (**Settings → Debug → ADB Enabled**, Meta PIN required — the switch turns off at every reboot, so re-enable it after any restart), then from a computer on the same network:

```
adb connect <portal-ip>:5555
adb install stillwatch-wx.apk
```

Approve the debugging prompt on the Portal's screen, launch **Stillwatch WX** from the app grid, and enter your 5-digit postal code.

No `adb` on your computer? With ADB enabled as above, plug the Portal in with a USB-C data cable and install it from the browser with [OpenPortal](https://openportal.cc/apps/dev.portal.weather) (Chrome or Edge).

**Full step-by-step instructions, including USB install, updating, and troubleshooting: [INSTALL.md](INSTALL.md).**

Verify your download against the release signing certificate:

```
SHA-256: 9C:8D:30:23:61:CD:1B:B6:16:47:3E:DB:5E:AC:FC:C0:7F:AF:84:15:F2:75:CB:9C:62:29:90:9D:84:43:CB:7A
```

(`apksigner verify --print-certs stillwatch-wx.apk` prints the fingerprint of the APK you have.)

## Build from source

Framework-only: no Gradle, no AndroidX, just `javac`, `d8`, and `aapt`
driven by the Makefile.

- OpenJDK 21 (verified with 21.0.13.1)
- Android SDK build-tools 37.0.0
- Android platform android-36 (`android.jar` is the compile classpath;
  the app itself targets API 28 — Portal Gen 1 runs Android 9)
- GNU make

```
make        # produces build/portal-weather.apk
```

(If the checkout has no `assets/` directory, create it — empty is
fine — before running `make`; the Makefile passes it to `aapt`.)

The default build signs with the Android debug keystore
(`~/.android/debug.keystore`), which is fine for your own device. Never
distribute a debug-signed build; sign releases with your own keystore.

Background photos ship in the release APK (see Photo credits below) but
are not included in this source repo. The app runs fine without them — it
falls back to a plain dark background. To add your own, drop 1280×800
JPGs into `assets/` named `bg_<name>.jpg` for the names in `ALL_BGS` in
`MainActivity.java`.

## Data credits

- **Open-Meteo** — forecast and air-quality data,
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
  https://open-meteo.com
- **National Weather Service / NOAA** — alerts and the backup forecast
  (api.weather.gov). US government works, public domain.
- **FEMA IPAWS-OPEN** — EAS alert feed. Alerts originate with
  federal, state, and local authorities; the credit is a courtesy.
- **FCC** — county lookup (Census Block API), used to aim IPAWS civil
  alerts at the right county. US government work, public domain.
- **Zippopotam.us** — fallback ZIP-code lookup (api.zippopotam.us),
  contacted only when Open-Meteo geocoding fails.
- **ipwho.is** — the optional ZIP suggestion at first setup (geo-IP).
  Tapping Detect ZIP sends your device's public IP address to
  ipwho.is to suggest a ZIP; nothing is sent unless you tap it.
- **RainViewer** — radar imagery, via its public API (free for
  personal and educational use with attribution, per RainViewer's
  API terms as read Dec 25, 2026). https://www.rainviewer.com
- **Esri** — satellite and basemap tiles; the radar view renders
  its attribution as "Map © Esri, OSM" (OpenStreetMap
  contributors).

## Photo credits

The background photos bundled in the release APK, as credited on the
app's face. All bundled photos were cropped and/or resized to fit the
display; the licenses linked below are the licenses of the original
works. The photos are not covered by the PolyForm license (see
License, below): each photo, including its cropped or resized form,
stays under its own linked license, and BY-SA photos are shared
under that same BY-SA license.

- Clear day — Photo: kosun · [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) · via Openverse
- Clear night — Photo: ESO/Y. Beletsky · [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) · via Openverse
- Partly cloudy — Photo: shirishpoudel07 · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Overcast — Photo: Provko · [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) · via Openverse
- Drizzle — Photo: Gabriele Diwald · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Rain — Photo: Ian Livesey · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Storm — Photo: Bidgee · [CC BY-SA 3.0 AU](https://creativecommons.org/licenses/by-sa/3.0/au/) · via Openverse
- Snow — Photo: Elliott Chau · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Fog — Photo: Bonnie Moreland · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Partly cloudy, night — Photo: Rawpixel · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Overcast, night — Photo: Patrick Fore · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Drizzle, night — Photo: Rawpixel · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Rain, night — Photo: Mary · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Storm, night — Photo: Rawpixel · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Snow, night — Photo: Teddy Kelley · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Fog, night — Photo: Aleks Dahlberg · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Christmas — Photo: Rawpixel · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- New Year — Photo: Adam Whitlock · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Halloween — Photo: Jonathan Desrosiers · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- July 4 — Photo: Travel Photographer · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Valentine's Day — Photo: Element5 Digital · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- St. Patrick's Day — Photo: Y. Jauregui-Sánchez · [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) · via Openverse
- Easter — Photo: Bonnie Moreland · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Thanksgiving — Photo: Bonnie Moreland · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Mother's Day — Photo: Free Nature Stock · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Father's Day — Photo: Rok B · [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) · via Openverse
- Opposite Skies beach — Photo: KevinMena · [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · via Openverse
- Opposite Skies beach — Photo: Matheenfaiz · [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) · via Openverse
  (Anantara Kihavah aerial, Wikimedia Commons)

**Disclaimer:** Stillwatch WX is a hobby project. It is **not an official
alert channel and must not be relied on for life-safety decisions.** For
warnings that matter, keep a NOAA Weather Radio and your local alerting
authorities in the loop.

Alerts are the least-tested part of Stillwatch. Don't rely on it as your
only source of weather safety information — feedback is welcomed.

## Known limitations

- **The alert tone has never had a live end-to-end test.** During
  development there was no way to simulate a genuine NWS alert for the
  test location — no test alert was ever received on the device. The
  tone path was verified by code inspection and by playing the tones
  from the Settings "Test Alert Sound" button, and the alert banner
  and night-face takeover layouts were exercised with temporary
  on-screen triggers, but the first real severe warning will be this
  system's first full live trial. Treat the tone as best-effort
  until it has fired for real at least once. (Stated by the
  developer, Dec 12, 2026: "I had no way to simulate NWS alert" —
  recorded here so it is known before anyone relies on it.)
- **Postal-code setup takes the first matching place.** A 5-digit
  code is resolved to Open-Meteo's first matching place, and the
  same code can exist in several countries. After setup, check the
  place name on the face — if it names the wrong town, the code
  landed on a different match.
- **Outside the US, alert polling still runs.** The Settings card
  is replaced by the "US locations" line, but the app keeps polling
  the US alert feeds and the main-face chip can show a
  partial-alerts state for a non-US location.

## License

Source-available under the **PolyForm Noncommercial License 1.0.0** (see
`LICENSE`). In plain terms: you may use, copy, modify, and share the
software for noncommercial purposes — personal projects, research,
education, and porting it to other Portal hardware all count. Commercial
use is not permitted. PolyForm Noncommercial is not an OSI-approved
open-source license; it is a source-available license with a
noncommercial condition.
---

*Research you can trust.*

*Co-Researched & Co-Created With Muse*

*I set the direction for this app and worked iteratively with Muse (Henry) on the building, testing, and releases. I reviewed the findings, ruled on the changes, and revised the final version to match my judgment.*

*We collaborated, argued and iterated from this repo's creation on December 14, 2026 through the v2.94 release on December 25, 2026, which published the Stutter tone and deleted the v2.92 asset.*
