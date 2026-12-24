# Auxiliary detector dataset and training

This pipeline is for a **separate** YOLO detector with three classes:
- `0 table`: visible playing-surface/table polygon or box (use one consistent annotation convention).
- `1 pocket`: annotate each visible pocket opening separately.
- `2 cue_stick`: cue shaft/stick only; do not label aim guides or UI lines.

## Required dataset
Place a legally usable, manually reviewed dataset at:
```
dataset/
  images/train/  images/val/
  labels/train/  labels/val/
```
Each image requires a matching YOLO `.txt` label file (empty only when genuinely no target is present). Use normalized `class x_center y_center width height` rows. Keep frames from the same match/session in only one split to prevent near-duplicate leakage. Include varied table skins, zoom, lighting, occlusion, cue angles, and pocket visibility. Aim for hundreds of independent gameplay frames per class before treating results as useful; more varied data is better.

## Run
```bash
python -m pip install ultralytics==8.3.0 pyyaml
python scripts/train_pool_aux.py --data dataset --weights yolo11n.pt --epochs 80 --imgsz 640 --batch 8
```
The script audits train/validation folders, missing label files, class IDs, normalized boxes and class presence before training. It exports ONNX after training and writes `training-data-audit.json`.

## Important safeguards
- Do not use the existing ball detector's labels as table/pocket/cue-stick labels.
- Auto-proposed OpenCV boxes are pseudo-labels, not ground truth; manually review/correct every box before training.
- A successful training run is not proof of accuracy. Review per-class precision/recall, confusion matrix, and predictions on held-out matches before shipping.
- This model is not yet integrated into Android. Keep classical fallback and hide guides when confidence/geometry checks fail.
- Spin and shot power are not classes in this detector; they require separate temporal data and a separately validated model.

## Visual annotation review (before training)

Install Pillow and generate box overlays:
```bash
python -m pip install pillow
python scripts/review_pool_dataset.py --data dataset --split both --out dataset-review
```
Open every image in `dataset-review/train` and `dataset-review/val`. Green = table, amber = pocket opening, blue = cue stick. Confirm each box tightly covers the intended object; delete false boxes and add missed objects in the original YOLO label files. The script flags missing label files and malformed rows but cannot judge semantic correctness automatically. Do not start training until every preview is manually checked and the train/validation sets contain different gameplay sessions.
