# ScreenShare AI (Android)

A minimal Android screen-understanding app. It uses Android's MediaProjection consent dialog, so the user chooses **Entire screen** or **Only one app** where the OS offers that choice. The app captures frames only while sharing is active; tapping **Ask AI about latest frame** sends the latest JPEG and the typed question to Google's Gemini API.

## Build
Open the `ScreenShareAI` directory in Android Studio with JDK 17 and Android SDK 35. Sync Gradle, then build the debug APK.

## Use
1. Install and open the app.
2. Enter your own Gemini API key (created in Google AI Studio).
3. Tap Start screen sharing and approve Android's system prompt; choose the share scope offered by Android.
4. Switch to the selected app/screen, then return to ScreenShare AI.
5. Ask a question. Only the latest frame is sent when you tap Ask.
6. Tap Stop screen sharing to end capture.

## Privacy
Capture is visible through Android's MediaProjection system UI and an ongoing foreground notification. Frames are held in memory and are not uploaded continuously. On Ask, the latest frame and question are sent to Google's Gemini API using your API key. Do not share passwords, payment data, or other sensitive screens. API key is stored only in the app's current in-memory field; it is not committed to this repository.

## Limitations
This MVP analyzes a still frame on demand; it is not continuous live conversation. Android may prevent capture of protected/secure content. Android versions and device manufacturers may vary in whether the picker offers app-only sharing. API usage may incur charges or be subject to Google's quotas. This initial scaffold must pass CI/device testing before it should be treated as a release APK.
