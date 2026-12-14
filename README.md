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

## Step 3 — ball-detection dataset preparation

- The app can collect up to 200 table-only frames locally after the user explicitly enables sampling.
- Use **Export training frames (ZIP)** to package the saved images and open Android's share sheet. Choose ChatGPT to attach the ZIP here, if available.
- Export includes only images in Pictures/PoolAimGuideDataset. The app does not upload them automatically; the user chooses the destination in the share sheet.
- Detection labels are: cue_ball, solid, stripe, eight_ball. Standard 8-ball layouts contain one cue ball, seven solids (1–7), seven stripes (9–15), and one black 8-ball. The model must detect individual ball positions and classify each visible ball.
- The ZIP contains raw images only. It is not a trained model. Training and accuracy evaluation begin after representative game frames are reviewed and labelled.
