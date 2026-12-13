# PoolAimGuide

Experimental Android 8 Ball Pool visual aim-assistant prototype.

## Implemented in this build
- User-approved Android screen capture using MediaProjection.
- Non-touchable transparent overlay.
- OpenCV green-felt table-region proposal and Hough-circle ball candidates.
- Cue-ball candidate scoring from a multi-pixel HSV patch instead of a fixed assumed table position.
- Direct pocket-path candidates, ghost-ball contact estimates, and simple one-cushion reflected-path candidates.
- Basic obstruction checks against detected ball centres.
- Unit tests for shot planner empty/invalid/clear-table cases.

## Not yet verified / limitations
- Table detection currently targets green felt and uses a bounding rectangle; it is not a calibrated rail/pocket detector.
- Ball candidates come from Hough circles and can include false positives or miss balls.
- Cue-ball colour scoring can confuse a white stripe/highlight with the cue ball.
- Pocket locations are estimated from table bounds, not individually detected.
- Collision, spin, speed, throw, cushion elasticity, and multi-rail physics are simplified; the lines are suggestions, not guaranteed shot predictions.
- No persistent multi-frame ball tracking or temporal smoothing is implemented.
- No test has been performed on the user's actual Android device/gameplay. Frame rate, overlay alignment, capture recursion, and game compatibility remain unverified.

Do not rely on the guides as guaranteed shot outcomes. The app does not automate aiming, taps, or shots.

## Build
GitHub Actions runs `gradle clean testDebugUnitTest assembleDebug` and publishes a debug APK prerelease.
