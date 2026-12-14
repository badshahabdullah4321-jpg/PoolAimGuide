# PoolAimGuide AI training

This is the first reproducible training run for the detector. It fine-tunes YOLOv8n on the public MIT-licensed `nhantu2107/pool-detection` dataset (16 numbered billiard-ball classes).

## Important domain limitation

This dataset contains billiards imagery, not verified 8 Ball Pool mobile-game screenshots. The resulting checkpoint is a **baseline model only**, not a game-ready model. Before calling it trained for the actual game, it must be evaluated and fine-tuned on labelled screenshots from the game, including table/pocket annotations. No accuracy claim is made until a held-out game-screenshot test is completed.

## Run

The GitHub Actions workflow `Train Pool Detection AI` runs on changes to this directory or via manual dispatch. It trains on CPU for a short baseline pass and uploads `best.pt` plus metrics as an Actions artifact. This is a baseline experiment, not final production training.

Dataset source: https://huggingface.co/datasets/nhantu2107/pool-detection  
Dataset card declares MIT; check upstream terms and attribution before redistribution.
