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
