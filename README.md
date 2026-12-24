# Driveline Maps by Rockland Autotek

Offline maps and turn-by-turn navigation for head units, built on
[CoMaps](https://codeberg.org/comaps/comaps) (Apache License 2.0) with OpenStreetMap data.

This repo holds only the branding and the build scripts. GitHub Actions downloads the
CoMaps source, applies the branding, and builds:

- **DrivelineMaps.apk**: install on the head unit (works on 32- and 64-bit units, Android 5+)
- **DrivelineMaps-USB-maps.zip**: the offline maps for the regions in `branding/branding.json`

## Change the branding

Everything is in `branding/`:

| File | What it is |
|---|---|
| `branding.json` | app name, company, **phone number**, website, map regions |
| `app-icon.png` | launcher icon for older Android (512×512) |
| `res/drawable/ic_launcher_*.xml` | launcher icon for Android 8+ |
| `company-logo.png` | (optional) logo on the About screen; the app icon is used if missing |

Region names must match CoMaps' names, e.g. `"New York"`, `"New Jersey"`, `"US_Connecticut"`,
`"Pennsylvania"`, `"Massachusetts"`.

## Build

1. One time only: add the 4 secrets from `github-secrets.txt` (Settings > Secrets and variables > Actions).
2. Actions tab > **Build Driveline Maps** > **Run workflow**. Takes about 1-2 hours.
3. When it's green: **Releases** (right side of the repo page) > newest build > download the APK and the map zip.

## Install on a customer's unit

1. Unzip `DrivelineMaps-USB-maps.zip` and copy the `DrivelineMaps` folder to the top of a USB stick.
2. Install `DrivelineMaps.apk` on the unit.
3. Open the app. On first start tap **Import maps from USB**, pick the stick, wait, tap **Open map**.
4. Later, to add or refresh maps: menu > **Import maps from USB**.

## Updating

Run the workflow again; it builds from the newest CoMaps release and pulls fresh maps.
New app versions can need new maps, so give customers the new map pack with a new APK.
Keep the same signing key forever, or updates won't install over the old app.

## Credits and license

Driveline Maps is a rebranded build of CoMaps (© CoMaps contributors, Apache License 2.0;
its LICENSE and NOTICE files ship inside the app). Map data © OpenStreetMap contributors (ODbL).
"Driveline Maps" and the Driveline logo are not affiliated with or endorsed by CoMaps.
