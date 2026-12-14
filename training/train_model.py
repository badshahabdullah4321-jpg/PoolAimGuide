from pathlib import Path
import os
import yaml
from huggingface_hub import snapshot_download
from ultralytics import YOLO

ROOT = Path("training_data").resolve()
ROOT.mkdir(parents=True, exist_ok=True)

# Download with a Hugging Face token when configured. Single-worker downloads
# reduce anonymous/shared-runner rate-limit pressure and resume cached files.
snapshot_download(
    repo_id="nhantu2107/pool-detection",
    repo_type="dataset",
    local_dir=str(ROOT),
    token=os.environ.get("HF_TOKEN") or None,
    max_workers=1,
    allow_patterns=[
        "train/**", "valid/**", "test/**", "data.yaml",
        "README.md", "README.dataset.txt", "README.roboflow.txt"
    ],
)

data_file = ROOT / "data.yaml"
if not data_file.exists():
    raise FileNotFoundError("Dataset download did not contain data.yaml")

config = yaml.safe_load(data_file.read_text(encoding="utf-8"))
config["path"] = str(ROOT)
config["train"] = "train/images"
config["val"] = "valid/images"
config["test"] = "test/images"
if "names" not in config:
    config["names"] = {i: str(i) for i in range(16)}
fixed_yaml = Path("pool_data.yaml")
fixed_yaml.write_text(yaml.safe_dump(config, sort_keys=False), encoding="utf-8")

model = YOLO("yolov8n.pt")
model.train(
    data=str(fixed_yaml.resolve()),
    epochs=5,
    imgsz=640,
    batch=4,
    workers=2,
    device="cpu",
    patience=3,
    project="training_runs",
    name="pool_ball_baseline",
    exist_ok=True,
    plots=True,
    cache=False,
)
best = Path("training_runs/pool_ball_baseline/weights/best.pt")
if not best.exists():
    raise FileNotFoundError("Training finished without producing best.pt")
print(f"TRAINING_ARTIFACT={best.resolve()}")
