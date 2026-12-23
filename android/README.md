# Sweet Book unified Android builds

Make all changes in app/src. This one tree includes Home, Messenger, floating chat, file handling, notifications and the existing upload queue. Each variant uses the same original hosted app. Original Sweet Book is the primary full app. The Bubbles variant remains compatible with its existing package. Messenger uses its old icon and starts at /messages. No account or device storage is copied between packages.

| Installation | Application ID | Previous code | 1.31 code |
|---|---|---:|---:|
| Sweet Book | com.sweetbook.online | 22 | 23 |
| Bubbles | com.sweetbook.bubbles | 9 | 10 |
| Momo Messenger | com.sweetbook.messenger | 12 | 13 |

## Build every update together

On Linux use Bash, Python 3, JDK, ECJ 3.39.0, platform 35 and Android build tools 35.0.1. From the source root set ANDROID_SDK_ROOT and ECJ_JAR to absolute paths. Optionally set SB_PLATFORM to android.jar and SB_BUILD_TOOLS to the tools directory. Increment the versionName and versionCode once in android/app/AndroidManifest.xml for each future update. The script adds fixed offsets for the two original apps. Check all distributed version codes before release.

    export SB_OUT="$(mktemp -d)"
    bash android/unified.sh all
    python3 tests/unified-android.py "$SB_OUT"
    node build.mjs
    node tests/chat-download-controls.mjs
    python3 tests/native-picker.py

Run the unified script for every native release. The inner app/build.sh defaults to Bubbles and is not a complete release. The shared script builds all variants together and does not deploy, install or automatically push APK updates to users.

## Owner signing and on-device checks

Use separate trusted signing contexts for original and Bubbles. Set SB_KEYSTORE to the correct protected path and SB_ALIAS to its authorized alias privately. Never put the signing key or password in source or chat. Run each command only under its matching signing context. The signing tools prompt locally and check the public certificate before copying signed.apk. Use fresh output folders. Do not ship aligned.apk.

    bash android/unified.sh online --sign
    bash android/unified.sh messenger --sign

Switch to the Bubbles identity for this command.

    bash android/unified.sh bubbles --sign

Original Sweet Book and Messenger SHA-256 certificate b7adba01b2716482edfdb5dcaa8ccdd9102d2c01d6d59394c7ec774d2a8b3501
Bubbles SHA-256 certificate dd3139b2f431c65bf377389b77ed75e483e9698dc8edc718b5576f56512e8a3c

Compare package, certificate and version against the target installed app. On a test device use adb install -r for matching builds only. Never uninstall, downgrade or clear data as a workaround. Confirm the existing session, local preferences, chats and upload jobs survive. Test Download → Save to Files and Download → Browser, no browser, cancellations, interrupted downloads, group access removal, backgrounding, and offline hash checks. Test Messenger handoff, notifications, bubbles and biometric sign-in. Hold rollout pending these tests. An APK cannot update the hosted backend. Keep the existing Sites project and deploy only after verifying the live revision and access.
