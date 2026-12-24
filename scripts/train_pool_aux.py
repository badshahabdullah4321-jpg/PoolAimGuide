#!/usr/bin/env python3
"""Train an auxiliary YOLO detector for table, pockets and cue stick.

Expected dataset layout:
  dataset/images/{train,val}/*
  dataset/labels/{train,val}/*
YOLO class IDs: 0=table, 1=pocket, 2=cue_stick.
The script refuses missing/empty splits and invalid labels; it never invents labels.
"""
from pathlib import Path
import argparse
import collections
import json
import yaml
from ultralytics import YOLO

NAMES = ["table", "pocket", "cue_stick"]

def inspect_split(root: Path, split: str):
    images = root / "images" / split
    labels = root / "labels" / split
    if not images.is_dir() or not labels.is_dir():
        raise SystemExit(f"Missing {split} split: expected {images} and {labels}")
    image_files = [p for p in images.rglob("*") if p.suffix.lower() in {".jpg", ".jpeg", ".png", ".webp"}]
    if not image_files:
        raise SystemExit(f"No images found in {images}")
    counts = collections.Counter()
    for image in image_files:
        label = labels / (image.stem + ".txt")
        if not label.is_file():
            raise SystemExit(f"Missing label file for {image}: {label}")
        for line_no, line in enumerate(label.read_text().splitlines(), 1):
            parts = line.split()
            if len(parts) != 5:
                raise SystemExit(f"Invalid YOLO row {label}:{line_no}; expected 5 values")
            try:
                cls = int(parts[0]); xywh = [float(v) for v in parts[1:]]
            except ValueError:
                raise SystemExit(f"Non-numeric label at {label}:{line_no}")
            if cls not in range(len(NAMES)):
                raise SystemExit(f"Unknown class {cls} at {label}:{line_no}")
            x, y, w, h = xywh
            if not all(0 <= v <= 1 for v in (x, y, w, h)) or w <= 0 or h <= 0:
                raise SystemExit(f"Invalid normalized box at {label}:{line_no}")
            counts[NAMES[cls]] += 1
    return len(image_files), dict(counts)

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", default="dataset")
    ap.add_argument("--weights", default="yolo11n.pt")
    ap.add_argument("--epochs", type=int, default=80)
    ap.add_argument("--imgsz", type=int, default=640)
    ap.add_argument("--batch", type=int, default=8)
    ap.add_argument("--device", default="")
    args = ap.parse_args()
    root = Path(args.data).resolve()
    summary = {}
    for split in ("train", "val"):
        n, counts = inspect_split(root, split)
        summary[split] = {"images": n, "boxes": counts}
    for cls in NAMES:
        if not summary["train"]["boxes"].get(cls) or not summary["val"]["boxes"].get(cls):
            raise SystemExit(f"Class '{cls}' must have labelled boxes in both train and val")
    data_file = root / "pool_aux.yaml"
    data_file.write_text(yaml.safe_dump({
        "path": str(root), "train": "images/train", "val": "images/val",
        "names": {i: name for i, name in enumerate(NAMES)}
    }, sort_keys=False))
    Path("training-data-audit.json").write_text(json.dumps(summary, indent=2))
    model = YOLO(args.weights)
    results = model.train(data=str(data_file), epochs=args.epochs, imgsz=args.imgsz,
                          batch=args.batch, device=args.device or None,
                          project="runs/pool_aux", name="table_pocket_cue_stick",
                          patience=20, seed=42, deterministic=True)
    best = Path(results.save_dir) / "weights" / "best.pt"
    if not best.is_file():
        raise SystemExit("Training finished but best.pt was not produced")
    trained = YOLO(str(best))
    trained.export(format="onnx", imgsz=args.imgsz, opset=17, simplify=False, dynamic=False)
    print(f"TRAINING_COMPLETE best={best}")
    print("CLASS_MAPPING 0=table 1=pocket 2=cue_stick")
    print("Review validation metrics and inspect predictions before app integration.")

if __name__ == "__main__":
    main()
