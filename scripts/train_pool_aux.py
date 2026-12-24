#!/usr/bin/env python3
"""Train an auxiliary YOLO detector for table/pockets, optionally cue stick.

Expected dataset layout:
  dataset/images/{train,val}/*
  dataset/labels/{train,val}/*
  dataset/pool_aux.yaml

Supported class maps (contiguous IDs starting at zero):
  0=table, 1=pocket
  0=table, 1=pocket, 2=cue_stick

The YAML names are authoritative. Cue-stick labels are optional, but must never
be fabricated from in-game aiming guides or UI lines.
"""
from pathlib import Path
import argparse
import collections
import json
import yaml
from ultralytics import YOLO

ALLOWED_CLASS_MAPS = (
    ["table", "pocket"],
    ["table", "pocket", "cue_stick"],
)
IMAGE_SUFFIXES = {".jpg", ".jpeg", ".png", ".webp"}


def load_class_names(data_file: Path):
    if not data_file.is_file():
        raise SystemExit(
            f"Missing dataset YAML: {data_file}. Create pool_aux.yaml with "
            "names: {0: table, 1: pocket} (cue_stick is optional)."
        )
    try:
        config = yaml.safe_load(data_file.read_text()) or {}
        raw_names = config["names"]
        if isinstance(raw_names, list):
            names = raw_names
        elif isinstance(raw_names, dict):
            names = [raw_names[i] if i in raw_names else raw_names[str(i)]
                     for i in range(len(raw_names))]
        else:
            raise TypeError("names must be a list or integer-keyed mapping")
    except (KeyError, TypeError, ValueError, yaml.YAMLError) as exc:
        raise SystemExit(f"Invalid dataset YAML {data_file}: {exc}")
    if names not in ALLOWED_CLASS_MAPS:
        raise SystemExit(
            "Unsupported class map. Expected [table, pocket] or "
            "[table, pocket, cue_stick] with contiguous IDs; got "
            + repr(names)
        )
    return names, config


def inspect_split(root: Path, split: str, names):
    images = root / "images" / split
    labels = root / "labels" / split
    if not images.is_dir() or not labels.is_dir():
        raise SystemExit(f"Missing {split} split: expected {images} and {labels}")
    image_files = sorted(
        p for p in images.rglob("*") if p.suffix.lower() in IMAGE_SUFFIXES
    )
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
                cls = int(parts[0])
                xywh = [float(v) for v in parts[1:]]
            except ValueError:
                raise SystemExit(f"Non-numeric label at {label}:{line_no}")
            if cls not in range(len(names)):
                raise SystemExit(f"Unknown class {cls} at {label}:{line_no}")
            x, y, w, h = xywh
            if not all(0 <= v <= 1 for v in (x, y, w, h)) or w <= 0 or h <= 0:
                raise SystemExit(f"Invalid normalized box at {label}:{line_no}")
            counts[names[cls]] += 1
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
    data_file = root / "pool_aux.yaml"
    names, config = load_class_names(data_file)
    summary = {"class_names": names, "splits": {}}
    for split in ("train", "val"):
        n, counts = inspect_split(root, split, names)
        summary["splits"][split] = {"images": n, "boxes": counts}
        for cls in names:
            if not counts.get(cls):
                raise SystemExit(
                    f"Class '{cls}' must have labelled boxes in {split}; "
                    "remove that class from YAML only if it is genuinely not part "
                    "of this dataset."
                )

    # Keep the dataset's declared class mapping; only normalize path/split fields.
    config.update({
        "path": str(root),
        "train": "images/train",
        "val": "images/val",
        "names": {i: name for i, name in enumerate(names)},
    })
    data_file.write_text(yaml.safe_dump(config, sort_keys=False))
    Path("training-data-audit.json").write_text(json.dumps(summary, indent=2))

    model = YOLO(args.weights)
    run_name = "table_pocket" if len(names) == 2 else "table_pocket_cue_stick"
    results = model.train(
        data=str(data_file), epochs=args.epochs, imgsz=args.imgsz,
        batch=args.batch, device=args.device or None,
        project="runs/pool_aux", name=run_name,
        patience=20, seed=42, deterministic=True,
    )
    best = Path(results.save_dir) / "weights" / "best.pt"
    if not best.is_file():
        raise SystemExit("Training finished but best.pt was not produced")
    trained = YOLO(str(best))
    trained.export(format="onnx", imgsz=args.imgsz, opset=17,
                   simplify=False, dynamic=False)
    print(f"TRAINING_COMPLETE best={best}")
    print("CLASS_MAPPING " + " ".join(
        f"{i}={name}" for i, name in enumerate(names)
    ))
    print("Review per-class metrics and held-out-session predictions before app integration.")


if __name__ == "__main__":
    main()
