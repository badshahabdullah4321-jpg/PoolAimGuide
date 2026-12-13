# PoolAimGuide — Step 1 Foundation

A deliberately minimal app-startup baseline for rebuilding PoolAimGuide step by step.

## Step 1 scope
- Application ID: `com.poolguide.app`
- Kotlin Android application; minSdk 24, targetSdk 35, compileSdk 35
- Java/Kotlin JVM target 17
- Launcher activity starts without requesting permissions
- Basic UI interaction check and reset button
- No MediaProjection, overlay permission, screen capture, vision processing, or aiming guides are enabled in Step 1

## User test
1. Install the Step 1 debug APK.
2. Open PoolAimGuide and confirm **STEP 1 READY**.
3. Tap **Run basic UI check** and confirm **STEP 1 UI CHECK PASSED** appears.
4. Tap **Reset check** and confirm **STEP 1 READY** returns.
5. Report whether installation, launch, and both buttons work. If anything fails, send the exact error or a screenshot.

## Automated checks
GitHub Actions runs clean unit tests and a debug APK build. Passing CI confirms compilation and unit tests only; it does not prove device installation or gameplay behavior.

Do not add screen capture, table detection, ball detection, or overlay until the user confirms Step 1 works on-device.
