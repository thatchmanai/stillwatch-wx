# Installing Stillwatch WX on a Meta Portal

Stillwatch WX is distributed as a signed APK through GitHub Releases. There is no Play Store listing; the Portal has no Google services. Installation uses ADB, the Android Debug Bridge included in Portal firmware (Settings → Debug → ADB Enabled). Nothing in this procedure modifies system software, and it can be undone by uninstalling the app.

## What you need

- A Meta Portal (Gen 1, 2018) or Portal Mini, updated to the latest available firmware and connected to your Wi-Fi network.
- A computer on the same network, with `adb` installed (part of Google's free Android platform-tools).
- Optionally, a USB-C **data** cable. Charge-only cables will not work.
- About ten minutes.

## If you are working with an AI assistant

An assistant with shell access on your computer can run every computer-side step in this guide for you. The steps on the Portal itself — entering your PIN and approving the debugging prompt — must be done by you, on the device. Never give your Meta PIN to an assistant or type it anywhere other than the Portal's own screen.

## Step 1 — Download and verify the APK

Download `stillwatch-wx.apk` from the Releases page of this repository. To confirm the file is the genuine release, check its signing certificate against the fingerprint below — take the fingerprint from this repository's page on github.com itself, not from any file that arrived alongside a download:

```
apksigner verify --print-certs stillwatch-wx.apk
```

The certificate SHA-256 must read:

```
9C:8D:30:23:61:CD:1B:B6:16:47:3E:DB:5E:AC:FC:C0:7F:AF:84:15:F2:75:CB:9C:62:29:90:9D:84:43:CB:7A
```

(`apksigner` ships with the Android SDK build-tools. If you skip verification, at least download only from this repository's Releases page.)

## Step 2 — Enable ADB on the Portal

On the Portal:

1. Open **Settings**.
2. Open **Debug**.
3. Tap **ADB Enabled** and enter your Meta account PIN when asked.

Two things to know about this switch:

- **It turns itself off at every reboot.** If the Portal restarts at any point — a power cut counts — re-enable it before trying to connect. This is the single most common cause of a failed install.
- While it is on, the Portal listens for ADB connections on your local network. A new computer cannot connect until you approve it on the Portal's screen (Step 4), but if your network is shared or untrusted, turn ADB off again when you finish installing.

## Step 3 — Find the Portal's IP address

On the Portal, open **Settings → Wi-Fi** and tap your connected network to see its IP address (it will look like `192.168.1.42`). Your router's device list shows the same information. Write the address down; Step 4 needs it.

## Step 4 — Connect and install

On the computer, in the folder where you downloaded the APK:

```
adb connect <portal-ip>:5555
adb install stillwatch-wx.apk
```

The first connection puts an **"Allow USB debugging?"** prompt on the Portal's screen (it says USB even though the connection is over Wi-Fi). Tap **Allow**. Checking "Always allow from this computer" makes later connections, including update installs, go through without the prompt. Only check it on a computer you own and trust — it authorizes that computer for future connections without asking. Turning **ADB Enabled** off blocks connections while it is off, but does not revoke a saved authorization; this guide has not verified a revoke route on the Portal.

`adb install` should end with `Success`.

**USB alternative:** connect the computer to the Portal's USB-C port with a data cable — on the Portal Mini the port is behind the speaker grille at the back; the charger stand is power-only. Skip `adb connect`; run `adb devices` to confirm the Portal is listed, then the same `adb install` command.

## Step 5 — Launch and set your location

Open the Portal's app grid and launch **Stillwatch WX**. On first run it opens Settings with the ZIP keypad already up. Enter your 5-digit postal code and tap **Look up ZIP** — or tap **Detect ZIP** to have the app suggest one from your network address. Forecasts work worldwide; severe-weather alerts are US only. The app ships with no location baked in and fetches nothing for a place you have not chosen.

## Updating

Download the newer APK and repeat Step 4's `adb install`. Release builds are all signed with the same key, so an update installs over the old version and keeps your settings. Remember Step 2: after any reboot, ADB needs re-enabling first.

## Troubleshooting

- **`adb connect` fails, or "connection refused."** ADB is off — usually because the Portal rebooted. Re-enable it (Step 2) and confirm the IP address (Step 3); the address can change if your router reassigns it.
- **The device shows as "unauthorized."** The Allow prompt was not accepted. Run `adb disconnect`, then `adb connect` again, and watch the Portal's screen for the prompt.
- **`INSTALL_FAILED_UPDATE_INCOMPATIBLE`.** A copy of the app signed with a different key is already installed — typically a debug build. Uninstall it first with `adb uninstall dev.portal.weather`, then install again. This erases the app's settings.
- **The install reports Success but the app is not in the grid.** Check **Settings → Apps** for Stillwatch WX. If it is listed there, restarting the Portal brings the grid up to date — no reinstall needed.
- **`adb devices` over USB shows nothing.** The cable is charge-only, or it is plugged into the charger stand instead of the device's USB-C port. Use a data cable connected to the Portal itself.

## Uninstalling

Uninstall from **Settings → Apps → Stillwatch WX** on the Portal, or with `adb uninstall dev.portal.weather`. Turning ADB back off is **Settings → Debug → ADB Enabled**.
