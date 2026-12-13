# PoolAimGuide

Experimental Android 8 Ball Pool visual aim-assistant prototype.

## Implemented in the current test branch
- User-approved Android screen capture using MediaProjection; setup activity is locked to landscape so capture and overlay coordinates start in the game's orientation.
- Non-touchable transparent overlay mapped from captured frame dimensions.
- Green-felt table-region proposal with rectangular/aspect/fill checks.
- Two-pass Hough-circle ball candidates plus an independent non-felt contour fallback inside an inset table region.
- Conservative cue-ball scoring from a multi-pixel HSV sample; ambiguous cue selection suppresses guides.
- Guides remain hidden unless table, cue ball, object balls and shot candidates pass the detector.
- On first activation, waits for a dispersed post-break ball layout and five consecutive stable table frames; after activation it can continue with fewer balls. A sustained return to a menu/no-table screen or a stable new-rack layout resets the match gate for the next game.
- Direct pocket-path candidates, ghost-ball contact estimates, and simple one-cushion reflected-path candidates; the planner caps the overlay at four direct and two bank alternatives to avoid a wall of lines.
- Basic obstruction checks against detected ball centres.
- Planner input guards for non-finite coordinates and targets outside the table.
- JVM regression tests for planner validity, blocked paths, and default result state.

## Known limitations — not a validated final product
- Table detection is still a green-felt heuristic and uses a bounding rectangle, not calibrated four-rail and six-pocket detection.
- Ball candidates may still be missed or falsely detected; contour fallback can merge touching balls or include felt markings.
- Cue-ball colour scoring can reject a real cue ball or confuse it with a white stripe/highlight.
- Pocket locations are estimated from table bounds, not individually detected.
- Ball positions are not persistently tracked or motion-predicted across frames; only table-region stability is checked.
- Collision, spin, speed, throw, cushion elasticity, and multi-rail physics are simplified; lines are estimates, not guaranteed shot predictions.
- The post-break startup gate can delay or prevent activation if the detector cannot see enough balls or if balls remain tightly grouped.
- No test has been performed on the user's actual Android device/gameplay. Frame rate, overlay alignment, capture rotation, and game compatibility remain unverified.

Do not rely on the guides as guaranteed shot outcomes. The app does not automate aiming, taps, or shots.

## Build
GitHub Actions runs `gradle --no-daemon clean testDebugUnitTest assembleDebug` on pushes to `main` and `fix/ball-detection-rework`, and publishes a debug APK prerelease.
