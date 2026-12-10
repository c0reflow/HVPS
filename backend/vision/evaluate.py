"""Synthetic evaluation benchmark for HVPS ORB+RANSAC matcher."""

from __future__ import annotations

import json
import tempfile
import time
from pathlib import Path

import cv2
import numpy as np

from matcher import match_query


def main() -> None:
    fixtures = Path(__file__).resolve().parent.parent / "data" / "fixtures"
    manifest = fixtures / "manifest.json"
    cache = fixtures / "descriptors_cache.npz"
    ref_l01 = cv2.imread(str(fixtures / "references" / "l01.jpg"))

    cases = []
    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)

        # 1. Rotation + scale
        cases.append(("rotation_scale", fixtures / "queries" / "l01_query.jpg", "L01"))

        # 2. Perspective warp
        h, w = ref_l01.shape[:2]
        src = np.float32([[0, 0], [w, 0], [w, h], [0, h]])
        dst = np.float32([[30, 20], [w - 40, 35], [w - 20, h - 25], [25, h - 30]])
        persp = cv2.warpPerspective(ref_l01, cv2.getPerspectiveTransform(src, dst), (w, h))
        p_persp = tmp_dir / "persp.jpg"
        cv2.imwrite(str(p_persp), persp)
        cases.append(("perspective", p_persp, "L01"))

        # 3. Brightness variation (darkened)
        dark = cv2.convertScaleAbs(ref_l01, alpha=0.55, beta=-15)
        p_dark = tmp_dir / "dark.jpg"
        cv2.imwrite(str(p_dark), dark)
        cases.append(("brightness_dark", p_dark, "L01"))

        # 4. Gaussian blur
        blur = cv2.GaussianBlur(ref_l01, (5, 5), 1.2)
        p_blur = tmp_dir / "blur.jpg"
        cv2.imwrite(str(p_blur), blur)
        cases.append(("blur", p_blur, "L01"))

        # 5. Partial occlusion (25% corner)
        occ = ref_l01.copy()
        occ[0 : h // 2, 0 : w // 2] = 0
        p_occ = tmp_dir / "occlusion.jpg"
        cv2.imwrite(str(p_occ), occ)
        cases.append(("occlusion_25pct", p_occ, "L01"))

        # 6. Unrelated negative
        cases.append(("unrelated", fixtures / "queries" / "unrelated.jpg", None))

        results = []
        for name, img_path, expected in cases:
            t0 = time.perf_counter()
            res = match_query(img_path, manifest, cache, lat=23.7301, lon=90.4201, accuracy_m=15.0)
            ms = round((time.perf_counter() - t0) * 1000.0, 2)
            matched = res.get("landmarkId") if res.get("status") == "ok" else None
            results.append({
                "case": name,
                "expected": expected,
                "matched": matched,
                "inliers": res.get("inliers", 0),
                "latencyMs": ms,
                "pass": matched == expected,
            })

    pos = [r for r in results if r["expected"] is not None]
    neg = [r for r in results if r["expected"] is None]
    summary = {
        "note": "Synthetic fixture evaluation only; not real-world field accuracy.",
        "positiveSuccessRate": f"{sum(r['pass'] for r in pos)}/{len(pos)}",
        "falsePositiveRate": f"{sum(not r['pass'] for r in neg)}/{len(neg)}",
        "avgLatencyMs": round(sum(r["latencyMs"] for r in results) / len(results), 2),
        "cases": results,
    }
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
