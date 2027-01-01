# Waze Patches

Google Maps and OLED themes, Google Maps report icons, normal-sized detailed
report markers, a local badge selector, unlocked driver moods, Android Auto setup, and
report icons and alerts on the car's instrument cluster. Eleven separate patches in one Morphe source.

## Install with Morphe

1. Install [Morphe](https://morphe.software/) and [add this patch source](https://morphe.software/add-source?github=aaayd/waze-patches&name=Waze%20Patches).
2. Download the **original ARM64 `.apkm`** from the [latest release](https://github.com/aaayd/waze-patches/releases/latest).
3. In Morphe, choose Waze and select that file from Downloads. Select the features you want from the eleven independent patches listed below.
4. Patch and install Waze, then open it and sign in.

Prefer a ready-made app? Install the **patched ARM64 `.apk`** from the same release.
It uses a different signing key from phone-built copies. For an existing Morphe
installation, update through Morphe using the same key.

### If the source will not download

In **Sources > + > Remote**, paste:

```text
https://raw.githubusercontent.com/aaayd/waze-patches/refs/heads/main/patches-bundle.json
```

Or download the `.mpp` from the latest release and select it through
**Sources > + > Local**.

## Choose your patches

- **Selectable map themes:** Original, Google Maps and OLED map colours.
- **Selectable report icon packs:** switch between Waze and Google Maps icons.
- **Detailed report icons at normal sizes:** detailed markers at the expected size, including when zoomed out.
- **Rank badge selector:** change your local badge appearance.
- **Unlock driver moods:** expose the bundled moods.
- **Android Auto setup:** include the installer and setup prompt for the Android Auto fix.
- **Speed camera sound below speed limit:** enable camera audio at or below the limit.
- **Patched YouTube Music support:** choose a Morphe or ReVanced YouTube Music in Waze's audio player.
- **Android Auto police alert distance:** adjust when police/enforcement heads-up alerts appear.
- **Instrument cluster map icons:** always show speed cameras, police, closures and other reports on the cluster map.
- **Instrument cluster alerts:** show speed camera, police, hazard and other alerts on the instrument cluster too.

Enable any combination. The ready-made APK includes all eleven.

## Where the settings are

Every patch setting is in one place: open **Waze > Settings** and scroll to the **Patches**
section, just above the section that holds **Planned drive**. Only the patches you enabled
are listed. The badge selector is the exception: it stays on the mood screen, next to the
moods it decorates.

## Themes and icons

Open **Waze > Settings > Patches**:

- **Themes:** choose Original, Google Maps or OLED separately for light and dark mode.
- **Icon pack:** Google Maps is the default when no pack has been selected. You can switch to Waze original. Existing choices are kept.
- Tap **Apply & restart** after changing a theme or icon pack.

Traffic, road closures, blocked lanes and stopped-car reports use red icons in
the Google Maps pack. Enable **Detailed report icons at normal sizes** to keep
specific report artwork when zooming out.

Missing or incompatible individual icons keep Waze's artwork. Check the patch
log or **Icon pack > Icon warnings** for details. Missing badge artwork hides only
that choice. Unrecognisable hooks or a broken icon schema still stop the affected patch.

## Police alert distance

Enable **Android Auto police alert distance**, then open
**Waze > Settings > Patches > Police alert distance**.

Enter **50 to 10,000 metres** and tap **Apply**. The default is **1,200 metres**.
The screen shows Waze's live values for normal roads, freeways and fallback.
**Use original** restores the distances captured before the first override.
Use it before removing this patch if you want those original values back.

This changes the Android Auto heads-up distance settings. Waze still needs an
available report, and spoken warnings follow its own rules. Actual in-car alert
timing needs your test; automated checks verify the patch and config handling.

## Instrument cluster map icons

Waze can draw a second map on the car's instrument cluster (behind the wheel).
It normally shows no report icons there: Waze only adds them when a setting sent by
its servers is on, and then only for reports along your route. Screen size or
resolution is not involved.

Enable **Instrument cluster map icons** when patching to always show the same speed
cameras, police, road closures and other reports as the main map, with or without a
route. No extra setup is needed. The main map and the server setting are not changed.
Requires Waze 5.18.5.0 or later. Your car and Android Auto must already show the Waze
map on the cluster; how it looks there still needs your test.

## Instrument cluster alerts

Waze shows alerts such as speed cameras, police and hazards only on the main Android
Auto screen. Enable **Instrument cluster alerts** when patching to show the same alert
on the instrument cluster for as long as it is open on the main screen.

- The cluster copy has the alert's icon, title and text. It has no buttons, because the
  cluster cannot be touched.
- While a turn card is showing, the alert appears below it. Otherwise it takes the turn
  card's place.
- It works without a route too. Android Auto normally gives the cluster to Waze only
  while Waze reports that it is navigating, so with no route the patch reports navigation
  for as long as an alert is open and stops when it closes. The alert is sent in the turn
  card's place. Reporting navigation ends guidance in another navigation app, so if you
  run one alongside Waze, untick **Also show when no route is set** in
  **Waze > Settings > Patches > Cluster alerts**.
- It disappears when Waze dismisses the alert, when you answer or close it on the main
  screen, and when it times out.

Android Auto and the car decide which parts of the cluster screen are drawn; only the map
is guaranteed. If the alert does not appear, open
**Waze > Settings > Patches > Cluster alerts** and try another placement:

- **Below the turn card** (default): sent as the picture under the turn card.
- **In place of the turn card:** replaces the turn card while the alert is open.
- **Android Auto alert:** asks Android Auto to show its own alert on the cluster.
- **Off.**

The choice applies from the next alert, without restarting. Requires Waze 5.15.5.0 or
later and a car that shows the Waze map on the cluster. In-car behaviour needs your test;
automated checks verify the hooks, not what a car draws.

## Speed camera sound below the limit

Enable **Speed camera sound below speed limit** when patching. No extra setup
is needed. Keep speed camera **Alert while driving** enabled in Waze and use
**Sound on** or **Alerts only**. This does not override mute or add missing cameras.
The setting is reapplied at startup and after configuration updates. Waze may
persist the native setting even after this patch is removed. Driving audio still
needs a device test; automated checks verify the setting and hooks.

## Waze missing from Android Auto?

1. Include the **Android Auto setup** patch when patching Waze. Install and start [Shizuku](https://shizuku.rikka.app/guide/setup/) using wireless debugging. Phone-only setup requires Android 11 or later.
2. Open Waze and sign in. Accept **Android Auto setup**, or open it from **Settings > Patches > Android Auto setup**.
3. Install the included **Waze AA Installer** when prompted. Allow Waze to install apps if Android asks.
4. Open Waze AA Installer, grant it Shizuku access and tap **Repair Android Auto visibility**. Confirm the Waze update in Android's installer.
5. Open **Android Auto > Customise launcher** and enable Waze, then reconnect to the car.

This reinstalls your current Waze without uninstalling it or clearing its data.
For future patches, choose **Waze AA Installer** in Morphe's installer chooser.
Start Shizuku again after restarting your phone. If the setup row is missing,
repatch with **Android Auto setup** enabled. Themes are optional.

## Patched YouTube Music

Enable **Patched YouTube Music support** when patching. Waze normally only offers
the Play Store YouTube Music in its audio player, so a copy patched with Morphe
or ReVanced shows as not installed. With this patch, Waze also offers any installed
repackaged YouTube Music (for example `app.morphe.android.apps.youtube.music`),
using the same settings Waze's server sends for the original app.

Open **Waze > Settings > Audio player** (or the music button on the map) and pick it.
If you install the patched YouTube Music after Waze, restart Waze once. The
original YouTube Music keeps working. Waze's server list must still include
YouTube Music for your region. Adapted from
[Pilotkosinus/morphe-waze-patches](https://github.com/Pilotkosinus/morphe-waze-patches);
playback control needs your test on a phone.

## Supported Waze versions

The current [pinned compatibility matrix](ci/compatibility_fixtures.json) covers
**4.100.1.0, 5.15.5.0, 5.18.5.0, 5.21.0.0, 5.24.0.2, 5.24.5.0, 5.26.0.0,
5.28.5.0 and 5.28.90.901**, ARM64. All eleven patches are build-tested except
**Detailed report icons at normal sizes** and **Instrument cluster map icons** on
4.100.1.0 and 5.15.5.0, whose older renderer and cluster map are unsupported, and
**Instrument cluster alerts** on 4.100.1.0, which has no cluster screen.

Every push and pull request tests runtime discovery across these versions,
including deliberately renamed methods, fields and base classes. Weekly builds
also rebuild the APKs and validate each patch selection. Hooks use signatures,
call relationships and data flow; uncertain or ambiguous matches stop publication.
Use the original package provided with the latest release. Phone and Android Auto
behaviour still needs device testing.

## Updates

The repository checks for new Waze releases every night at **00:00 UTC**.
It builds and publishes only when Waze's upstream versionCode increases, with
no downgrade in its version number. Patch bundle updates alone do not trigger a release.
Morphe's source updater supplies new patch bundles. If a new Waze version cannot
be patched successfully, the previous working release stays available.

[Build and release notes](BUILDING.md)

Police-distance hook adapted from [dowjames](https://github.com/dowjames/morphe-patches#android-auto-police-alert-distance). [Third-party notices](THIRD_PARTY_NOTICES.md).
