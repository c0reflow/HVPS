"""Optional MixVPR global place-retrieval module (CPU-compatible, L2-normalized)."""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

import cv2
import numpy as np

_MIXVPR_MODEL: Any = None
_MIXVPR_ERROR: str | None = None


def get_mixvpr() -> tuple[Any, str | None]:
    global _MIXVPR_MODEL, _MIXVPR_ERROR
    if _MIXVPR_MODEL is not None or _MIXVPR_ERROR is not None:
        return _MIXVPR_MODEL, _MIXVPR_ERROR
    try:
        import torch  # type: ignore

        local_repo = Path(__file__).resolve().parent / "vendor" / "MixVPR"
        if local_repo.exists():
            _MIXVPR_MODEL = torch.hub.load(str(local_repo), "get_model", source="local")
        else:
            _MIXVPR_MODEL = torch.hub.load("amaralibey/MixVPR", "get_model", trust_repo=True)
        _MIXVPR_MODEL.eval()
        return _MIXVPR_MODEL, None
    except Exception as exc:  # pragma: no cover
        _MIXVPR_ERROR = f"mixvpr_unavailable: {exc}"
        return None, _MIXVPR_ERROR


def extract_embedding(img_bgr: np.ndarray) -> np.ndarray | None:
    model, _ = get_mixvpr()
    if model is None:
        return None
    import torch  # type: ignore

    resized = cv2.resize(img_bgr, (320, 320))
    rgb = cv2.cvtColor(resized, cv2.COLOR_BGR2RGB).astype(np.float32) / 255.0
    tensor = torch.from_numpy(rgb).permute(2, 0, 1).unsqueeze(0)
    with torch.no_grad():
        emb = model(tensor).squeeze(0).cpu().numpy().astype(np.float32)
    norm = float(np.linalg.norm(emb))
    return emb / norm if norm > 1e-8 else emb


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
    return {"available": True, "candidates": scores[:top_k]}
