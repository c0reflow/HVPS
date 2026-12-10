"""Generate separate reference and evaluation fixture images for HVPS."""

from __future__ import annotations

import json
from pathlib import Path

import cv2
import numpy as np


def make_landmark_image(seed: int, label: str) -> np.ndarray:
    """Create a deterministic high-feature synthetic landmark image."""
    rng = np.random.default_rng(seed)
    img = np.full((600, 800, 3), 235, dtype=np.uint8)
    for _ in range(45):
        x1, y1 = int(rng.integers(20, 780)), int(rng.integers(20, 580))
        x2, y2 = int(rng.integers(20, 780)), int(rng.integers(20, 580))
        color = tuple(int(c) for c in rng.integers(20, 200, size=3))
        if rng.random() > 0.5:
            cv2.rectangle(img, (x1, y1), (x2, y2), color, 2)
        else:
            cv2.circle(img, (x1, y1), int(rng.integers(10, 60)), color, 2)
    cv2.putText(img, label, (80, 300), cv2.FONT_HERSHEY_SIMPLEX, 2.2, (15, 15, 15), 4)
    return img


def make_query_variant(ref: np.ndarray) -> np.ndarray:
    """Create a held-out query image with perspective/scale/brightness change."""
    h, w = ref.shape[:2]
    center = (w / 2, h / 2)
    mat = cv2.getRotationMatrix2D(center, 7.5, 0.92)
    warped = cv2.warpAffine(ref, mat, (w, h), borderValue=(200, 200, 200))
    return cv2.convertScaleAbs(warped, alpha=0.95, beta=8)


def main() -> None:
    root = Path(__file__).resolve().parent.parent / "data" / "fixtures"
    refs_dir = root / "references"
    queries_dir = root / "queries"
    refs_dir.mkdir(parents=True, exist_ok=True)
    queries_dir.mkdir(parents=True, exist_ok=True)

    landmarks = [
        {"id": "L01", "label": "North Gate Arch", "lat": 23.7301, "lon": 90.4201, "uncertaintyM": 10},
        {"id": "L02", "label": "Library Plaza", "lat": 23.7305, "lon": 90.4206, "uncertaintyM": 12},
        {"id": "L03", "label": "Science Courtyard", "lat": 23.7310, "lon": 90.4211, "uncertaintyM": 15},
    ]

    manifest_entries = []
    for idx, lm in enumerate(landmarks, start=1):
        ref_img = make_landmark_image(100 + idx, f"HVPS-{lm['id']}")
        ref_rel = f"references/{lm['id'].lower()}.jpg"
        cv2.imwrite(str(root / ref_rel), ref_img, [cv2.IMWRITE_JPEG_QUALITY, 90])

        query_img = make_query_variant(ref_img)
        cv2.imwrite(str(queries_dir / f"{lm['id'].lower()}_query.jpg"), query_img, [cv2.IMWRITE_JPEG_QUALITY, 88])

        manifest_entries.append({
            **lm,
            "referenceImages": [ref_rel],
        })

    unrelated = np.zeros((600, 800, 3), dtype=np.uint8)
    unrelated[:, :, 0] = np.linspace(40, 200, 800, dtype=np.uint8)
    unrelated[:, :, 1] = np.linspace(120, 220, 600, dtype=np.uint8)[:, None]
    cv2.imwrite(str(queries_dir / "unrelated.jpg"), unrelated, [cv2.IMWRITE_JPEG_QUALITY, 88])

    (root / "manifest.json").write_text(json.dumps({"landmarks": manifest_entries}, indent=2), encoding="utf-8")
    print(f"Generated fixtures in {root}")


if __name__ == "__main__":
    main()
