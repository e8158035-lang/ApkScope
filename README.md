# ApkScope

Android reverse-engineering lab. Open any APK/XAPK/APKS and ApkScope analyses it **on the phone**:
manifest, permissions, components, every layout control (buttons, onClick, ids, texts), DEX classes,
strings, endpoints, secrets, native libs, assets, signing — then builds a full "rebuild this app" master
prompt, fully offline (no API). Optional Live Capture (accessibility service, local only) records real
screens and taps of the app you choose and folds them into the prompt.

Build: push to `main` → GitHub Actions builds `ApkScope.apk` and publishes it under Releases → latest.
