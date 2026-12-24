# Auxiliary detector dataset and training

This pipeline trains a **separate** YOLO detector. It supports either:
- Two classes: `0 table`, `1 pocket`.
- Three classes: `0 table`, `1 pocket`, `2 cue_stick`.

The dataset's `pool_aux.yaml` declares the exact class map. Cue-stick is optional; only annotate the physical cue shaft/stick. Never label an in-game aiming guide or UI line as a cue stick.

## Required dataset

```
dataset/
  pool_aux.yaml
  images/train/  images/val/
  labels/train/  labels/val/
```

Each image requires a matching YOLO `.txt` label file (empty only when genuinely no target is present). Use normalized `class x_center y_center width height` rows. Keep complete matches/sessions in only one split to prevent near-duplicate leakage. Include varied table skins, zoom, lighting, occlusion, cue angles, and pocket visibility. Aim for hundreds of independent gameplay frames per class before treating results as useful.

Example two-class YAML:

```yaml
path: .
train: images/train
val: images/val
names:
  0: table
  1: pocket
```

## Run

```bash
python -m pip install ultralytics==8.3.0 pyyaml
python scripts/train_pool_aux.py --data dataset --weights yolo11n.pt --epochs 80 --imgsz 640 --batch 8
```

The script reads the class map from `pool_aux.yaml`, audits both splits, checks label files, class IDs, normalized boxes and class presence, writes `training-data-audit.json`, trains YOLO, and exports ONNX.

## Data quality and safeguards

- Auto-proposed or fixed-geometry boxes are provisional annotations, not ground truth. Manually inspect and correct every box before training.
- A train/validation split drawn from one recording is only a temporal split. It does **not** measure generalization to a different match, device, table skin, or camera layout.
- Do not use the existing ball detector's labels as table/pocket/cue-stick labels.
- Do not invent cue-stick labels when the physical stick is not visible.
- A successful training run is not proof of accuracy. Review per-class precision/recall, confusion matrix, and predictions on held-out matches before shipping.
- This model is not yet integrated into Android. Keep classical fallback and hide guides when confidence/geometry checks fail.
- Spin and shot power are not classes in this detector; they require separate temporal data and a separately validated model.
