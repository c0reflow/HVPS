"""Official MixVPR global place-retrieval module (CPU-compatible, 4096-d L2-normalized)."""

from __future__ import annotations

import json
import sys
from pathlib import Path
from typing import Any

import cv2
import numpy as np

_MIXVPR_MODEL: Any = None
_MIXVPR_ERROR: str | None = None

CKPT_NAME = "resnet50_MixVPR_4096_channels(1024)_rows(4).ckpt"
IMAGENET_MEAN = np.array([0.485, 0.456, 0.406], dtype=np.float32)
IMAGENET_STD = np.array([0.229, 0.224, 0.225], dtype=np.float32)


def get_mixvpr() -> tuple[Any, str | None]:
    global _MIXVPR_MODEL, _MIXVPR_ERROR
    if _MIXVPR_MODEL is not None or _MIXVPR_ERROR is not None:
        return _MIXVPR_MODEL, _MIXVPR_ERROR
    try:
        import torch  # type: ignore
        import torch.nn as nn  # type: ignore

        local_repo = Path(__file__).resolve().parent / "vendor" / "MixVPR"
        ckpt_path = local_repo / "checkpoints" / CKPT_NAME
        if not local_repo.exists() or not ckpt_path.exists():
            _MIXVPR_ERROR = f"mixvpr_checkpoint_missing: {ckpt_path}"
            return None, _MIXVPR_ERROR

        if str(local_repo) not in sys.path:
            sys.path.insert(0, str(local_repo))

        from models.backbones.resnet import ResNet  # type: ignore
        from models.aggregators.mixvpr import MixVPR  # type: ignore

        class _MixVPRNet(nn.Module):
            def __init__(self) -> None:
                super().__init__()
                self.backbone = ResNet(model_name="resnet50", pretrained=False, layers_to_crop=[4])
                self.aggregator = MixVPR(
                    in_channels=1024,
                    in_h=20,
                    in_w=20,
                    out_channels=1024,
                    mix_depth=4,
                    mlp_ratio=1,
                    out_rows=4,
                )

            def forward(self, x: Any) -> Any:
                return self.aggregator(self.backbone(x))

        raw = torch.load(str(ckpt_path), map_location="cpu", weights_only=False)
        state = raw.get("state_dict", raw) if isinstance(raw, dict) else raw
        net = _MixVPRNet()
        net.load_state_dict(state, strict=True)
        net.eval()
        _MIXVPR_MODEL = net
        return _MIXVPR_MODEL, None
    except Exception as exc:  # pragma: no cover
        _MIXVPR_ERROR = f"mixvpr_unavailable: {exc}"
        return None, _MIXVPR_ERROR


def extract_embedding(img_bgr: np.ndarray) -> np.ndarray | None:
    model, _ = get_mixvpr()
    if model is None:
        return None
    import torch  # type: ignore

    resized = cv2.resize(img_bgr, (320, 320), interpolation=cv2.INTER_AREA)
    rgb = cv2.cvtColor(resized, cv2.COLOR_BGR2RGB).astype(np.float32) / 255.0
    normed = (rgb - IMAGENET_MEAN) / IMAGENET_STD
    tensor = torch.from_numpy(normed).permute(2, 0, 1).unsqueeze(0)
    with torch.inference_mode():
        emb = model(tensor).squeeze(0).cpu().numpy().astype(np.float32)
    norm = float(np.linalg.norm(emb))
    if not np.isfinite(norm) or norm <= 1e-8:
        return None
    return emb / norm


def retrieve_top_k(query_bgr: np.ndarray, manifest_path: Path, cache_path: Path, top_k: int = 3) -> dict[str, Any]:
    model, err = get_mixvpr()
    if model is None:
        return {"available": False, "reason": err or "mixvpr_unavailable", "candidates": []}

    q_emb = extract_embedding(query_bgr)
    if q_emb is None:
        return {"available": False, "reason": "embedding_failed", "candidates": []}

    emb_cache = cache_path.with_suffix(".mixvpr.npz")
    if not emb_cache.exists():
        raw = json.loads(manifest_path.read_text(encoding="utf-8"))
        landmarks = raw.get("landmarks", []) if isinstance(raw, dict) else raw
        vecs: dict[str, np.ndarray] = {}
        for lm in landmarks:
            for idx, rel in enumerate(lm.get("referenceImages", [])):
                img = cv2.imread(str((manifest_path.parent / rel).resolve()))
                if img is not None:
                    v = extract_embedding(img)
                    if v is not None:
                        vecs[f"{lm['id']}__{idx}"] = v
        np.savez_compressed(str(emb_cache), **vecs)

    scores: list[dict[str, Any]] = []
    with np.load(str(emb_cache)) as data:
        for key in data.files:
            lm_id = key.split("__")[0]
            sim = float(np.dot(q_emb, data[key]))
            scores.append({"landmarkId": lm_id, "similarity": round(sim, 4)})
    scores.sort(key=lambda x: x["similarity"], reverse=True)
    return {"available": True, "embeddingDim": int(len(q_emb)), "candidates": scores[:top_k]}
