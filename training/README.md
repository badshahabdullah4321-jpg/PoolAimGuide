# PoolAimGuide AI training

## Game-screen detector training

The training workflow fine-tunes open-source Ultralytics YOLOv8n on the public **8ballpool-detection** Roboflow Universe dataset, version 3 (CC BY 4.0). This dataset is specifically tagged for the 8 Ball Pool game UI and includes classes for balls, holes, force, guideline, play area, spin and white/cue ball.

Dataset page: https://universe.roboflow.com/prince-vpily/8ballpool-detection  
License: CC BY 4.0. Retain the dataset attribution and license notice when redistributing derived weights.

## Required one-time setup

Create a free Roboflow account and add its API key to this repository as an Actions secret named `ROBOFLOW_API_KEY` (Repository Settings → Secrets and variables → Actions → New repository secret). Do not put the key in source code or share it in chat.

## What this model does and does not learn

This dataset is game-specific, but its class list does **not** separately label all 1–15 ball numbers or every rule situation. The detector is therefore the first game-screen perception model, not the finished AI coach. Separate components are still required for numbered-ball recognition, legal 8-ball state/rule evaluation, cue/ball physics, multi-cushion bank shots, trick-shot search and overlay validation. These must be tested against held-out real 8 Ball Pool screenshots before calling the system production-ready.

## Training output

The workflow trains YOLOv8n for up to 50 epochs on CPU, validates the best checkpoint, exports `best.pt` and `best.onnx`, and uploads weights plus metrics as a GitHub Actions artifact. No accuracy or completion claim is made until the run succeeds and validation results are reviewed.
