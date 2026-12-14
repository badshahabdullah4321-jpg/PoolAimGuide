# PoolAimGuide

Android guidance-only foundation for 8 Ball Pool. The player aims and shoots manually.

## Step 2 — capture and overlay foundation

- Requests Android's one-session MediaProjection approval.
- Captures the display through an RGBA ImageReader using a two-image buffer.
- Drops stale frames with acquireLatestImage and always closes acquired images.
- Draws a transparent, non-focusable, non-touchable overlay.
- Provides an explicit stop action and releases projection, virtual display, reader, handler thread and overlay on shutdown.
- Does not detect balls, identify the table, or calculate shots yet.

The overlay is a technical test indicator, not aiming guidance. Screen content is processed locally and is not uploaded.
\n\n## Optional local training-frame collection\n\n- Start screen capture first, then tap **Start training-frame sampling** in the app.\n- Sampling is OFF by default and requires this explicit tap.\n- It saves only the fixed calibrated table crop (640x320 JPEG), at most one frame per second and at most 200 frames per capture session. It does not save the full screen or audio.\n- Images stay on-device in **Pictures/PoolAimGuideDataset**. Stop sampling with the same button; stopping screen capture also disables sampling.\n- These frames are raw, unlabelled examples. They are not a trained detector and do not create an aim guide by themselves.\n