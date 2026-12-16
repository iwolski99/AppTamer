# AppTamer — battery monitor, background limiter, app freezer & debloater (Shizuku, no root)

- **Battery:** per-app drain since the last full charge, sortable by background drain. Tap an app to restrict its background activity, move it to the Restricted standby bucket, force-stop or freeze it.
- **Debloat:** curated Samsung / partner bloat list (✅ safe / ⚠️ caution), plus all system and user apps. Disable or remove apps for your user. Everything is restorable.
- **Freezer:** freeze rarely used apps so they can't run at all; open them from AppTamer with one tap (it unfreezes them first). Optional auto-refreeze when the screen turns off.
- **History:** every change is logged with one-tap Undo.

Core system apps, your launcher, your keyboard, Shizuku and Termux are protected and can't be changed.

## Requirements
[Shizuku](https://shizuku.rikka.app/) running. On phones without root, Shizuku must be started again after each reboot. Frozen and removed apps stay that way without it; only new changes and battery stats need it.

## Install
Download `AppTamer.apk` from **Releases → latest** on your phone. Every push to `main` rebuilds it via GitHub Actions.

## Recovery
- Removed apps: Debloat → *Disabled / removed* → tap → Restore, or from a PC: `adb shell cmd package install-existing <package>`
- Disabled apps: `adb shell pm enable <package>`
