# Changelog

Stillwatch WX grew in the open on one Gen 1 Portal in Ohio. Versions
before 2.53 were the long climb from a static clock to a real weather
station; this changelog covers the final stretch to the first public
release.

## 2.94 — New alert tone style: Stutter
- The alternate alert sound is now Stutter: a two-tone pair
  chopped into short bursts — eight bursts, a pause, then
  eight more. Settings picks Classic (1050 Hz) or Stutter,
  as before; an install that had the previous alternate
  style selected gets Stutter in its place.
- Version strings updated to 2.94 throughout, including
  the radar view's User-Agent — the leftover disclosed in
  the 2.93 entry below is now current.
- This release is the first publication of everything in
  the 2.93 entry below (first-run ZIP entry); 2.93 was
  never released on its own.

## 2.93 — First-run ZIP entry, unhidden
- Fixed: on a fresh install (no location set yet), opening Settings
  left the ZIP keypad collapsed behind a "Change" button, hiding the
  manual ZIP entry path at the moment a first-run user needs it.
  With no location set, Settings now opens with the keypad
  already up; once collapsed, the button reads "Enter ZIP" until
  a location exists (then "Change", as before).
- Version strings (About fallback version, MainActivity HTTP
  User-Agent) updated to 2.93.
- Known leftover, disclosed: the radar view's requests still carry
  a "PortalWeather/2.92" User-Agent string. No behavior effect; it
  is named here rather than silently carried, and is left for the
  next version instead of rebuilding this one.

## 2.92 — Geography wording, corrected
- About's geography line now reads "Forecasts: worldwide · Alerts: US
  only · Setup: 5-digit postal code." Setup never was US-only: it takes
  any 5-digit postal code and Open-Meteo resolves it with its real
  country (the Zippopotam fallback lookup is the US-only part). The
  2.89 line overstated the restriction; the README's setup prose is
  corrected to match.
- Version-string coherence: the About fallback version and the HTTP
  User-Agent strings now carry the current version instead of stale
  ones left over from 2.90, 2.87, and 2.66.
- Release notes only: the README's photo credits now link each
  license (CC0, CC BY 4.0, CC BY-SA 4.0) and note that the bundled
  photos were cropped and/or resized to fit the display.

## 2.91 — Settings layout: aligned bottoms
- The two Settings columns now share a common bottom edge: both columns
  stretch to the same height and each column's last card (About on the
  left, Optional Details on the right) flexes to fill, so the cards end
  flush instead of ragged. Layout only — no text or behavior changes.

## 2.90 — Settings definitions
- Tap the **?** on a Settings card for a one-or-two-sentence definition
  of what that setting does, in a small overlay that dismisses with a
  tap. Six definitions: Display, Night Mode, Weather Source, Units,
  Weather Alerts, and Opposite Skies — each checked against what the
  code actually does. Night Mode's definition leads with the visible
  effect: the face switches to a simple, dim clock face overnight.

## 2.89 — Opposite Skies; alert honesty, stated
- **Opposite Skies**: from November through February the toggle is on by
  default (until the user changes it). Dreary daytime weather — cloudy,
  fog, drizzle, rain, or snow — between 7 AM and 7 PM local swaps the
  backdrop to a warm beach photo; two photos alternate by day. Sunny
  weather, nights, and holiday photos are untouched, and thunderstorms
  are deliberately not on the dreary list. The toggle label is stateful
  (ON — ACTIVE NOW / ON / OFF), with the description: "In winter, when
  the weather turns dreary between 7 AM and 7 PM, show a warm, sunny
  place instead."
- The alerts disclaimer now stands in the Settings alerts card and in
  About: "Alerts are the least-tested part of Stillwatch. Don't rely on
  it as your only source of weather safety information — feedback is
  welcomed."
- About carries the geography line: "Forecasts: worldwide · Alerts: US
  only · Setup: US ZIP codes."
- Sound-state awareness: the alerts card shows "Sound: on", or "SOUND:
  OFF — YOU WON'T HEAR ALERTS" with the cause (muted, volume 0, or Do
  Not Disturb) when the alert tone would not be heard; a live alert
  banner appends "(sound off)" in that state.

## 2.88 — units, geography, and the public tone default
- US/Metric units toggle in Settings: Fahrenheit/mph/inHg or
  Celsius/km/h/hPa, freeze threshold included. The default follows the
  resolved location's country (US → °F, metric countries → °C) until the
  user picks one.
- Non-US locations: the alert options and settings are hidden and
  replaced by one line, "Weather alerts are available for US locations,"
  keyed off the resolved location's country. They return if the location
  changes back to a US one.
- Fresh installs now default to the classic 1050 Hz alert tone; the EAS
  weekly-test sequence is opt-in. Stored choices on existing installs
  are untouched.
- A personal, date-specific background photo was removed from the app
  (rotation entry, trigger, and photo credit) — the release carries no
  personal content.

## 2.87 — Settings, rebuilt; corners per device
- Settings is rebuilt to the house style sheet (STYLE-SHEET.md): a
  pinned top strip (Settings · location · Detect · Change · Done —
  there is no Save; every control applies instantly) over two
  glass-card columns that fit one screen without scrolling.
- Frame corners are assigned by the device, with no user-facing
  profile feature: the original Portal (aloha) gets the rounded
  frame (6px inset, 64px radius); anything newer gets square
  corners (no inset, no radius, full-bleed).
- ZIP suggestion: on a fresh install, "Detect ZIP" offers the ZIP
  implied by the network connection (geo-IP via ipwho.is) as a
  confirm-first suggestion — never set silently.
- County lookup is patient: generous timeouts for the slow FCC
  endpoint, up to three background attempts, and an automatic retry
  chain after setup if the first attempt failed.
- About block (version, license, data credits) and Reset to
  Defaults (two-tap, erases the ZIP and every setting).
- Recent alerts on the Settings page shows the latest three with a
  count of the rest.

## 2.86 — designed failure states
- No-data face: when nothing has ever loaded (fresh install, a new ZIP
  whose first fetch hasn't landed, a cold start mid-outage), the face
  is the clock plus one plain-language sentence naming the problem —
  never a screen of placeholder dashes or a stray symbol.
- The app now watches connectivity itself and tells the three apart:
  no Wi-Fi, Wi-Fi connected but internet unreachable, and the weather
  service down. A status line names the current problem; the footer
  keeps its separate job of aging the data.
- Alert honesty: the two alert feeds (NWS, IPAWS) are tracked
  separately. A feed outage no longer reads as "all clear" — the chip
  says PARTIAL or ALERTS UNREACHABLE with the last successful check
  time, the surviving feed's alerts stay up, and an alert that expires
  while its feed is down is marked UNVERIFIED. Freshness only advances
  on a complete check of both feeds.
- Radar honesty: a frame composited from zero tiles is never shown as
  live radar; the panel says "Radar unavailable" when it has nothing,
  labels old frames "Radar stale" with their update time, and names a
  missing map or precipitation layer instead of letting an empty map
  read as "no rain."
- No fabricated values: fields a source doesn't publish (NWS humidity,
  rain chance, wind) are omitted rather than rendered as 0.
- Faster recovery: when connectivity returns, everything refetches at
  once, and failed sources retry on a 1-minute, then 5-minute backoff
  instead of waiting out the normal cadence.
- County lookup honesty: if the FCC county lookup behind IPAWS local
  alerts fails, Settings says so and offers a retry; changing ZIP no
  longer keeps the old ZIP's county.
- Small honesty fixes: a display error persists in the footer until a
  render actually succeeds; the 7-day strip no longer keeps a previous
  render's leftover days; air quality only stamps its fetch time on
  success.

## 2.85 — second source, night takeover, honest staleness
- Second forecast source: the NWS gridpoint forecast is fetched
  alongside Open-Meteo every cycle. Open-Meteo failure fails over to
  NWS (UV/AQ hide — NWS doesn't publish them); a Settings choice
  (Weather source: Auto / Open-Meteo / NWS) can force either source.
- Cross-check note on the face when the two sources materially disagree
  on a high (5°F+) or rain chance (30+ points), naming both values.
- Night severe takeover: a tone-worthy alert replaces the night face
  with a full-screen red alert face until tapped; per-alert
  acknowledgment, new alerts re-escalate.
- Staleness cue: footer shows "Updated h:mm a" (12-hour), amber
  "N min ago" past 30 minutes, red STALE past 2 hours. Last-good forecast is cached to
  disk and rendered on cold start with its age applied.
- Alert history: the last 20 alerts (event, source NWS/IPAWS, tone or
  banner-only) under Settings → Recent alerts.
- Rain sentence in the narrative slot ("Rain starts around 4 PM, ends
  by 7 PM"; snow wording for snow codes).
- Pressure trend arrow (3-hour slope) added to the main detail line.

## 2.84 — publish prep
- Location scrub: no location is baked in. A fresh install opens to the
  Settings ZIP prompt ("set your ZIP to begin") and fetches nothing
  until a ZIP is chosen. Existing installs keep their saved location.
- Alert-sound choice in Settings: EAS weekly-test sequence or the
  classic 1050 Hz tone, persisted per device.

## 2.83 — moon, simplified
- The moon's rim stroke removed; the unlit disc is one solid gray-blue
  circle, per the owner's eye.

## 2.82 — the real moon
- The emoji moon in the hourly strip replaced by a drawn moon: phase
  from the actual lunation, lit in gray-blue (never yellow), and sized
  by the moon's true angular diameter that night — about 32 px near
  apogee, 37 px near perigee.

## 2.81 — IPAWS
- FEMA IPAWS-OPEN EAS feed added as a second alert source, filtered by
  county SAME code, merged and deduplicated with NWS alerts. Test
  traffic can never appear (only Actual alerts pass).

## 2.80 — EAS weekly-test tone
- The alert tone became a synthesized EAS weekly-test style sequence
  (SAME-style header bursts, two-tone attention signal, EOM bursts),
  generated in code — no audio file in the APK. (EAS was the code
  default in this version; 2.88 flipped the shipped default to the
  classic tone, EAS opt-in.)

## 2.79 — detail line fits, always
- Root-cause fix for detail-line truncation: the fitter now measures
  and sizes the text to its box (13–22 sp), pills slimmed, footer
  consolidated into one line.

## 2.73 — alert chip, finished
- The NWS ALERT ARMED chip gained a drawn speaker icon (arcs when
  armed, X when disarmed, gray when disarmed), a pulse after a tone
  sounds, and tap-to-toggle.

## 2.72 — plain naming
- The chip and Settings row say "NWS ALERT ARMED / DISARMED" in full.

## 2.71 — freeze notice
- When the coming night's low is at or below 32°F (before noon it
  reads tomorrow's daily low; after noon, the lower of today's and
  tomorrow's), the band shows "Freeze tonight · low NN°" in ice blue.

## 2.70 — the name
- The app is **Stillwatch WX** — app name and grid label, no truncation.

## 2.67–2.68 — a real app
- Launcher icon (the "Painterly Sky" mark) in five densities, proper
  resources — the app finally appears in the Portal's app grid.

## 2.66 — Conditions board
- Second page behind the clock, same glass box: feels-like, humidity,
  wind, gusts, UV now, pressure with 3-hour trend, dew point,
  visibility. Auto-returns after 5 idle minutes.

## 2.65 — panel-scoped gestures
- Two-finger swipes act on the panel they start over; a spread or close
  is a pinch, never a page turn.

## 2.62 — alert arming
- ALERT ARMED/DISARMED chip in the 7-DAY header; disarming gates only
  the tone, never the banner.

## 2.58–2.61 — radar
- Radar page (RainViewer, animated last 6 frames) sharing the hourly
  panel's slot; Dark/Color/Satellite map styles (Color default);
  rounded glass framing matched across panels.

## 2.57 — optional details
- Six opt-in detail toggles, all off by default: narrative summary,
  sunrise & sunset, wind direction & gusts, UV max, precipitation
  amounts, air quality.

## 2.53–2.56 — alerts arrive
- NWS severe-weather alerts: colored banner with rotation and
  tap-for-detail, polling every 5 minutes; the 1050 Hz tone for Severe
  and Extreme warnings, once per alert; the 7-DAY pills and fade-out
  finished; the daytime palette warmed to a 6000K white.
