# PoolAimGuide

Experimental Android 8 Ball Pool visual aim-assistant prototype.

## Implemented in the latest test build
- User-approved Android screen capture using MediaProjection.
- Non-touchable transparent overlay mapped from the actual captured frame dimensions.
- Conservative green-felt table-region proposal with rectangular/aspect/fill checks.
- Hough-circle ball candidates and conservative cue-ball scoring from a multi-pixel HSV patch.
- Guides remain hidden unless table, cue ball, object balls and shot candidates pass the detector.
- On first activation, waits for at least six ball candidates and five consecutive stable table frames before showing guides; after activation it can continue with fewer balls.
- Direct pocket-path candidates, ghost-ball contact estimates, and simple one-cushion reflected-path candidates.
- Basic obstruction checks against detected ball centres.

## Known limitations — not a validated final product
- Table detection is still a green-felt heuristic and uses a bounding rectangle, not calibrated four-rail and six-pocket detection.
- Ball candidates come from Hough circles; false positives and missed balls remain possible.
- Cue-ball colour scoring can reject a real cue ball or confuse it with a white stripe/highlight.
- Pocket locations are estimated from table bounds, not individually detected. Pocket anchors remain visible while shot guides stabilize.
- Ball centres now use short-window nearest-neighbour association and jitter damping; this is not a full velocity/trajectory tracker and does not infer missing detections.
- Collision, spin, speed, throw, cushion elasticity, and multi-rail physics are simplified; lines are estimates, not guaranteed shot predictions.
- The six-ball startup gate can delay or prevent activation if the detector cannot see enough balls.
- No test has been performed on the user's actual Android device/gameplay. Frame rate, overlay alignment, capture recursion, and game compatibility remain unverified.

Do not rely on the guides as guaranteed shot outcomes. The app does not automate aiming, taps, or shots.

## Build
GitHub Actions runs `gradle clean testDebugUnitTest assembleDebug` and publishes a debug APK prerelease.


## Additional development note
- Temporal ball-centre stabilization associates detections between adjacent frames and damps small position jitter. It deliberately drops stale associations after a short frame gap and does not claim trained tracking.


### Ball motion estimates
The temporal tracker now exposes per-detection image-plane velocity (pixels/second) for balls associated across consecutive frames. New or unmatched detections and frames after a tracking gap report zero/unknown motion rather than guessed velocity. These values are currently diagnostic inputs for later shot-speed and motion modelling; they are not calibrated world-space speed and do not infer spin.


### 8-ball strategy rule gate
A conservative strategy module now filters candidate targets for an open table, a supplied solids/stripes assignment, and an explicitly confirmed 8-ball-on state. It refuses to guess legal targets when the player's group is unknown. This is a rule-gating foundation, not a complete referee: turn, fouls, break status, group assignment and called-pocket requirements still need verified game-state inputs. The current detector does not yet reliably derive all of those facts from gameplay.
