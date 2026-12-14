from pathlib import Path
import os
import yaml
from roboflow import Roboflow
from ultralytics import YOLO

API_KEY = os.environ.get("ROBOFLOW_API_KEY", "").strip()
if not API_KEY:
    raise RuntimeError(
        "Missing ROBOFLOW_API_KEY. Add it as a GitHub Actions secret; "
        "never put the key in source code."
    )

# This is an 8 Ball Pool game-UI dataset, not generic billiards footage.
# Public project license: CC BY 4.0. Preserve attribution in distributions.
rf = Roboflow(api_key=API_KEY)
project = rf.workspace("prince-vpily").project("8ballpool-detection")
dataset = project.version(3).download("yolov8")

data_yaml = Path(dataset.location) / "data.yaml"
if not data_yaml.exists():
    raise FileNotFoundError(f"Roboflow export missing data.yaml: {data_yaml}")

config = yaml.safe_load(data_yaml.read_text(encoding="utf-8"))
config["path"] = str(Path(dataset.location).resolve())
fixed_yaml = Path("pool_game_data.yaml")
fixed_yaml.write_text(yaml.safe_dump(config, sort_keys=False), encoding="utf-8")

model = YOLO("yolov8n.pt")
model.train(
    data=str(fixed_yaml.resolve()),
    epochs=50,
    imgsz=640,
    batch=8,
    workers=2,
    device="cpu",
    patience=10,
    project="training_runs",
    name="poolaimguide_game_ui",
    exist_ok=True,
    plots=True,
    cache=False,
    seed=42,
)

best_path = Path("training_runs/poolaimguide_game_ui/weights/best.pt")
if not best_path.exists():
    raise FileNotFoundError("Training ended without producing best.pt")

best = YOLO(str(best_path))
metrics = best.val(data=str(fixed_yaml.resolve()), imgsz=640, device="cpu")
print(f"MAP50={metrics.box.map50:.6f}")
print(f"MAP50_95={metrics.box.map:.6f}")

onnx_path = best.export(format="onnx", imgsz=640, opset=12, simplify=True)
print(f"TRAINING_ARTIFACT={best_path.resolve()}")
print(f"ONNX_ARTIFACT={onnx_path}")
