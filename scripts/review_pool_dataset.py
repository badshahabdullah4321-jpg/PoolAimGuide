#!/usr/bin/env python3
"""Create visual review sheets for YOLO table/pocket/cue-stick annotations."""
from pathlib import Path
import argparse, json, math
from PIL import Image, ImageDraw, ImageFont

NAMES = {0: "table", 1: "pocket", 2: "cue_stick"}
COLORS = {0: (40, 210, 80), 1: (255, 190, 0), 2: (60, 170, 255)}
EXTS = {".jpg", ".jpeg", ".png", ".webp"}

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", default="dataset")
    ap.add_argument("--split", choices=["train", "val", "both"], default="both")
    ap.add_argument("--out", default="dataset-review")
    ap.add_argument("--thumb-width", type=int, default=480)
    args = ap.parse_args()
    root, out = Path(args.data), Path(args.out)
    splits = ["train", "val"] if args.split == "both" else [args.split]
    report = {"splits": {}, "errors": []}
    try:
        font = ImageFont.truetype("DejaVuSans.ttf", 15)
    except OSError:
        font = ImageFont.load_default()
    for split in splits:
        idir, ldir = root / "images" / split, root / "labels" / split
        if not idir.is_dir() or not ldir.is_dir():
            report["errors"].append(f"{split}: missing images/ or labels/ directory")
            continue
        target = out / split
        target.mkdir(parents=True, exist_ok=True)
        images = sorted(p for p in idir.rglob("*") if p.suffix.lower() in EXTS)
        counts = {name: 0 for name in NAMES.values()}
        reviewed, missing = 0, []
        for image_path in images:
            label_path = ldir / (image_path.stem + ".txt")
            if not label_path.is_file():
                missing.append(str(image_path))
                continue
            try:
                im = Image.open(image_path).convert("RGB")
                w, h = im.size
                draw = ImageDraw.Draw(im)
                rows = label_path.read_text().splitlines()
                for n, row in enumerate(rows, 1):
                    parts = row.split()
                    if len(parts) != 5:
                        raise ValueError(f"{label_path}:{n}: expected 5 columns")
                    cls = int(parts[0]); cx, cy, bw, bh = map(float, parts[1:])
                    if cls not in NAMES or not (0 <= cx <= 1 and 0 <= cy <= 1 and 0 < bw <= 1 and 0 < bh <= 1):
                        raise ValueError(f"{label_path}:{n}: invalid class or normalized box")
                    x1, y1 = (cx-bw/2)*w, (cy-bh/2)*h
                    x2, y2 = (cx+bw/2)*w, (cy+bh/2)*h
                    color = COLORS[cls]
                    draw.rectangle((x1,y1,x2,y2), outline=color, width=max(2, w//500))
                    draw.text((x1, max(0,y1-18)), NAMES[cls], fill=color, font=font, stroke_width=2, stroke_fill=(0,0,0))
                    counts[NAMES[cls]] += 1
                scale = min(1.0, args.thumb_width / w)
                if scale < 1:
                    im = im.resize((int(w*scale), int(h*scale)))
                im.save(target / (image_path.stem + ".jpg"), quality=88)
                reviewed += 1
            except Exception as exc:
                report["errors"].append(str(exc))
        report["splits"][split] = {"images_found": len(images), "review_previews": reviewed,
                                   "missing_label_files": missing, "box_counts": counts,
                                   "preview_directory": str(target)}
    out.mkdir(parents=True, exist_ok=True)
    (out / "review-report.json").write_text(json.dumps(report, indent=2))
    print(json.dumps(report, indent=2))
    if report["errors"] or any(x["missing_label_files"] for x in report["splits"].values()):
        raise SystemExit("REVIEW INCOMPLETE: fix errors/missing labels before training")
    print("VISUAL REVIEW SHEETS CREATED. Open every preview and correct labels manually before training.")

if __name__ == "__main__":
    main()
