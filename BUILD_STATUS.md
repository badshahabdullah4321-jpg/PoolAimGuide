# Build status

The Android debug workflow runs on pushes to `main` and `fix/ball-detection-rework`.

Each run executes:
- `gradle --no-daemon clean testDebugUnitTest assembleDebug`
- Uploads the debug APK as `PoolAimGuide-debug-apk`
- Publishes a prerelease APK tagged `test-<run number>`

A successful build verifies compilation and JVM unit tests only. It does not verify ball-detection accuracy, screen alignment, frame rate, or shot prediction in a live 8 Ball Pool session. The current branch remains experimental until those checks are performed on a real device.
