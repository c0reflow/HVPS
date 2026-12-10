"""Dataset importer and ORB descriptor cache builder for HVPS."""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
from typing import Any

import cv2
import numpy as np

MAX_DIM = 800
ORB_FEATURES = 1000


def resize_gray(image_path: Path, max_dim: int = MAX_DIM) -> np.ndarray | None:
    """Load an image as grayscale, downscale if needed, and normalize lighting."""
    img = cv2.imread(str(image_path), cv2.IMREAD_GRAYSCALE)
    if img is None:
        return None
    h, w = img.shape[:2]
    scale = max_dim / max(h, w)
    if scale < 1.0:
        img = cv2.resize(img, (int(w * scale), int(h * scale)), interpolation=cv2.INTER_AREA)
    clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))
    return clahe.apply(img)


def extract_sift(img: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """Extract SIFT keypoints (N, 2) float32 and descriptors (N, 128) float32."""
    sift = cv2.SIFT_create(nfeatures=ORB_FEATURES)
    kps, des = sift.detectAndCompute(img, None)
    if des is None or len(kps) == 0:
        return np.empty((0, 2), dtype=np.float32), np.empty((0, 128), dtype=np.float32)
    pts = np.array([kp.pt for kp in kps], dtype=np.float32)
    return pts, des.astype(np.float32)


def extract_orb(img: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """Extract ORB keypoints (N, 2) float32 and descriptors (N, 32) uint8."""
    orb = cv2.ORB_create(nfeatures=ORB_FEATURES)
    kps, des = orb.detectAndCompute(img, None)
    if des is None or len(kps) == 0:
        return np.empty((0, 2), dtype=np.float32), np.empty((0, 32), dtype=np.uint8)
    pts = np.array([kp.pt for kp in kps], dtype=np.float32)
    return pts, des


def load_manifest(manifest_path: Path) -> list[dict[str, Any]]:
    """Load landmark manifest JSON (list or {landmarks: [...]})."""
    data = json.loads(manifest_path.read_text(encoding="utf-8"))
    if isinstance(data, dict) and "landmarks" in data:
        return list(data["landmarks"])
    if isinstance(data, list):
        return data
    raise ValueError("Manifest must be a list or an object with 'landmarks'")


def build_cache(manifest_path: Path, cache_path: Path) -> dict[str, Any]:
    """Extract and cache ORB features for all reference images in manifest."""
    dataset_root = manifest_path.parent
    landmarks = load_manifest(manifest_path)
    arrays: dict[str, np.ndarray] = {}
    index: list[dict[str, Any]] = []

    for lm in landmarks:
        lm_id = str(lm["id"])
        refs = lm.get("referenceImages", [])
        ref_keys: list[str] = []
        for idx, rel_path in enumerate(refs):
            img_path = (dataset_root / rel_path).resolve()
            img = resize_gray(img_path)
            if img is None:
                continue
            pts, des = extract_sift(img)
            if len(des) == 0:
                continue
            key_prefix = f"{lm_id}__{idx}"
            arrays[f"{key_prefix}__pts"] = pts
            arrays[f"{key_prefix}__des"] = des
            ref_keys.append(key_prefix)

        index.append({
            "id": lm_id,
            "lat": float(lm["lat"]),
            "lon": float(lm["lon"]),
            "uncertaintyM": float(lm.get("uncertaintyM", 15.0)),
            "label": str(lm.get("label", lm_id)),
            "refKeys": ref_keys,
        })

    cache_path.parent.mkdir(parents=True, exist_ok=True)
    np.savez_compressed(str(cache_path), **arrays)
    meta_path = cache_path.with_suffix(".meta.json")
    meta_path.write_text(json.dumps({"landmarks": index}, indent=2), encoding="utf-8")
    return {"landmarks": len(index), "cachedRefs": sum(len(x["refKeys"]) for x in index)}


def main() -> None:
    parser = argparse.ArgumentParser(description="Build ORB descriptor cache from manifest.")
    parser.add_argument("--manifest", required=True, type=Path)
    parser.add_argument("--cache", required=True, type=Path)
    args = parser.parse_args()
    summary = build_cache(args.manifest, args.cache)
    print(json.dumps(summary))


if __name__ == "__main__":
    main()
