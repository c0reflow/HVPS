"""Optional XFeat learned local feature matcher (CPU-compatible)."""

from __future__ import annotations

from pathlib import Path
from typing import Any

import numpy as np

from geometric_verification import verify_homography

_XFEAT_MODEL: Any = None
_XFEAT_ERROR: str | None = None


def get_xfeat() -> tuple[Any, str | None]:
    global _XFEAT_MODEL, _XFEAT_ERROR
    if _XFEAT_MODEL is not None or _XFEAT_ERROR is not None:
        return _XFEAT_MODEL, _XFEAT_ERROR
    try:
        import torch  # type: ignore

        local_repo = Path(__file__).resolve().parent / "vendor" / "accelerated_features"
        if local_repo.exists():
            _XFEAT_MODEL = torch.hub.load(str(local_repo), "XFeat", source="local", pretrained=True, top_k=1000)
        else:
            raise FileNotFoundError("Install reviewed XFeat source and weights under vision/vendor/accelerated_features; runtime downloads are disabled")
        _XFEAT_MODEL.eval()
        return _XFEAT_MODEL, None
    except Exception as exc:  # pragma: no cover - optional dependency
        _XFEAT_ERROR = f"xfeat_unavailable: {exc}"
        return None, _XFEAT_ERROR


def match_xfeat(q_img: np.ndarray, r_img: np.ndarray, min_inliers: int = 12) -> dict[str, Any]:
    model, err = get_xfeat()
    if model is None:
        return {"available": False, "rejectionReason": err or "xfeat_unavailable"}

    import torch  # type: ignore

    with torch.no_grad():
        q_out = model.detectAndCompute(q_img, top_k=1000)[0]
        r_out = model.detectAndCompute(r_img, top_k=1000)[0]
        idx0, idx1 = model.match(q_out["descriptors"], r_out["descriptors"], min_cossim=0.82)

    if len(idx0) < min_inliers:
        return {"available": True, "goodMatches": int(len(idx0)), "inliers": 0, "rejectionReason": "insufficient_good_matches"}

    src_pts = q_out["keypoints"][idx0].cpu().numpy().reshape(-1, 1, 2).astype(np.float32)
    dst_pts = r_out["keypoints"][idx1].cpu().numpy().reshape(-1, 1, 2).astype(np.float32)
    geo = verify_homography(src_pts, dst_pts, q_img.shape[:2], len(idx0), min_inliers=min_inliers, ref_shape=r_img.shape[:2])
    return {
        "available": True,
        "goodMatches": int(len(idx0)),
        "inliers": geo.inliers,
        "inlierRatio": round(geo.inlierRatio, 4),
        "meanReprojErrorPx": round(geo.meanReprojErrorPx, 3),
        "spatialCoverage": round(geo.spatialCoverage, 4),
        "refSpatialCoverage": round(geo.refSpatialCoverage, 4),
        "boundaryValid": geo.boundaryValid,
        "homography": [[round(float(v), 5) for v in row] for row in geo.homography] if geo.homography is not None else None,
        "valid": geo.valid,
        "rejectionReason": geo.rejectionReason,
    }
