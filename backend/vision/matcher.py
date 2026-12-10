"""CPU-based ORB + BFMatcher + RANSAC visual localization worker for HVPS."""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
from typing import Any

import cv2
import numpy as np

from importer import build_cache, extract_orb, resize_gray

MIN_GOOD_MATCHES = 10
MIN_INLIERS = 20
RATIO_THRESH = 0.75
RANSAC_REPROJ_THRESH = 5.0


def haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Great-circle distance in meters between two WGS84 coordinates."""
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.atan2(math.sqrt(a), math.sqrt(1 - a))


def filter_candidates(
    landmarks: list[dict[str, Any]],
    lat: float | None,
    lon: float | None,
    accuracy_m: float | None,
) -> list[tuple[dict[str, Any], float]]:
    """Filter and rank landmarks by GPS vicinity, returning (landmark, gps_score)."""
    if lat is None or lon is None:
        return [(lm, 1.0) for lm in landmarks]
    acc = accuracy_m if accuracy_m is not None else 50.0
    scored: list[tuple[dict[str, Any], float, float]] = []
    for lm in landmarks:
        dist = haversine_m(lat, lon, float(lm["lat"]), float(lm["lon"]))
        radius = max(200.0, acc * 3.0 + float(lm.get("uncertaintyM", 15.0)))
        if dist <= radius:
            gps_score = max(0.2, 1.0 - (dist / (radius * 1.25)))
            scored.append((lm, gps_score, dist))
    if not scored:
        return [(lm, 0.5) for lm in landmarks]
    scored.sort(key=lambda item: item[2])
    return [(lm, gps_score) for lm, gps_score, _ in scored]


def match_query(
    query_path: Path,
    manifest_path: Path,
    cache_path: Path,
    lat: float | None = None,
    lon: float | None = None,
    accuracy_m: float | None = None,
) -> dict[str, Any]:
    """Match a query JPEG against cached landmark ORB descriptors."""
    meta_path = cache_path.with_suffix(".meta.json")
    if not cache_path.exists() or not meta_path.exists():
        build_cache(manifest_path, cache_path)

    img = resize_gray(query_path)
    if img is None:
        return {"status": "invalid_input", "error": "Unreadable image"}

    q_pts, q_des = extract_orb(img)
    if len(q_des) < MIN_GOOD_MATCHES:
        return {"status": "no_match"}

    meta = json.loads(meta_path.read_text(encoding="utf-8"))
    landmarks = filter_candidates(meta.get("landmarks", []), lat, lon, accuracy_m)
    if not landmarks:
        return {"status": "no_match"}

    bf = cv2.BFMatcher(cv2.NORM_HAMMING)
    best: dict[str, Any] | None = None

    with np.load(str(cache_path)) as cache:
        for lm, gps_score in landmarks:
            for key_prefix in lm.get("refKeys", []):
                r_pts = cache[f"{key_prefix}__pts"]
                r_des = cache[f"{key_prefix}__des"]
                if len(r_des) < 2:
                    continue

                knn = bf.knnMatch(q_des, r_des, k=2)
                good = [m for pair in knn if len(pair) == 2 and pair[0].distance < RATIO_THRESH * pair[1].distance for m in [pair[0]]]
                if len(good) < MIN_GOOD_MATCHES:
                    continue

                src_pts = np.float32([q_pts[m.queryIdx] for m in good]).reshape(-1, 1, 2)
                dst_pts = np.float32([r_pts[m.trainIdx] for m in good]).reshape(-1, 1, 2)
                H, mask = cv2.findHomography(src_pts, dst_pts, cv2.RANSAC, RANSAC_REPROJ_THRESH)
                if mask is None or H is None:
                    continue

                det = float(np.linalg.det(H[:2, :2]))
                if det < 0.1 or det > 10.0:
                    continue

                inlier_mask = mask.ravel().astype(bool)
                inliers = int(inlier_mask.sum())
                if inliers < MIN_INLIERS:
                    continue

                inlier_pts = src_pts[inlier_mask].reshape(-1, 2)
                span_x = float(inlier_pts[:, 0].max() - inlier_pts[:, 0].min()) / max(img.shape[1], 1)
                span_y = float(inlier_pts[:, 1].max() - inlier_pts[:, 1].min()) / max(img.shape[0], 1)
                spatial_spread = span_x * span_y
                if spatial_spread < 0.02:
                    continue

                inlier_ratio = inliers / max(len(good), 1)
                confidence = min(1.0, 0.45 * min(inliers / 40.0, 1.0) + 0.25 * inlier_ratio + 0.15 * min(spatial_spread / 0.25, 1.0) + 0.15 * gps_score)
                if confidence < 0.35:
                    continue

                uncertainty = round(float(lm["uncertaintyM"]) * (1.0 + (1.0 - confidence) * 0.5), 1)
                if best is None or confidence > best["_confidence"]:
                    best = {
                        "_confidence": confidence,
                        "status": "ok",
                        "source": "visual_vicinity",
                        "landmarkId": lm["id"],
                        "lat": lm["lat"],
                        "lon": lm["lon"],
                        "uncertaintyM": uncertainty,
                        "inliers": inliers,
                    }

    if best is None:
        return {"status": "no_match"}
    best.pop("_confidence", None)
    return best


def main() -> None:
    parser = argparse.ArgumentParser(description="Match query image against cached landmarks.")
    parser.add_argument("--image", required=True, type=Path)
    parser.add_argument("--manifest", required=True, type=Path)
    parser.add_argument("--cache", required=True, type=Path)
    parser.add_argument("--lat", type=float, default=None)
    parser.add_argument("--lon", type=float, default=None)
    parser.add_argument("--accuracy", type=float, default=None)
    args = parser.parse_args()

    result = match_query(
        args.image,
        args.manifest,
        args.cache,
        lat=args.lat,
        lon=args.lon,
        accuracy_m=args.accuracy,
    )
    print(json.dumps(result))


if __name__ == "__main__":
    main()
