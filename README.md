# PoolAimGuide

Experimental Android 8 Ball Pool visual aim-assistant prototype.

## Implemented in the latest test build
- User-approved Android screen capture using MediaProjection.
- Non-touchable transparent overlay mapped from the actual captured frame dimensions.
- Conservative green-felt table-region proposal with rectangular/aspect/fill checks.
- Hough-circle ball candidates and conservative cue-ball scoring from a multi-pixel HSV patch.
- Guides remain hidden unless table, cue ball, object balls and shot candidates pass the detector.
- On first activation, waits for at least six ball candidates and five consecutive stable table frames before showing guides; after activation it can continue with fewer balls.
- Candidate-ranked shot guidance: selects the lowest-cost clear direct route per object ball, with one-cushion reflected alternatives and basic obstruction checks. The graph/shortest-valid-path design is adapted independently from the MIT-licensed [8-Ball-Pool-Analysis](https://github.com/brandonabela/8-Ball-Pool-Analysis) project.
- Basic obstruction checks against detected ball centres.

## AI status
- This build does **not** contain a trained AI model yet. Table and ball detection still use OpenCV heuristics; the selected MIT project is a computer-vision/shot-analysis reference, not a pretrained AI detector.
- The current shot planner now ranks valid candidate routes and shows the best-cost route per detected object ball instead of overlaying every possible route.

## Known limitations — not a validated final product
- Table detection is still a green-felt heuristic and uses a bounding rectangle, not calibrated four-rail and six-pocket detection.
- Ball candidates come from Hough circles; false positives and missed balls remain possible.
- Cue-ball colour scoring can reject a real cue ball or confuse it with a white stripe/highlight.
- Pocket locations are estimated from table bounds, not individually detected.
- Ball positions are not persistently tracked or motion-predicted across frames; only table-region stability is checked.
- Collision, spin, speed, throw, cushion elasticity, and multi-rail physics are simplified; lines are estimates, not guaranteed shot predictions.
- The six-ball startup gate can delay or prevent activation if the detector cannot see enough balls.
- No test has been performed on the user's actual Android device/gameplay. Frame rate, overlay alignment, capture recursion, and game compatibility remain unverified.

Do not rely on the guides as guaranteed shot outcomes. The app does not automate aiming, taps, or shots.

## Build
GitHub Actions runs `gradle clean testDebugUnitTest assembleDebug` and publishes a debug APK prerelease.
