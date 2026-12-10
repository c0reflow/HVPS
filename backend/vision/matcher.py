"""CPU-based ORB + BFMatcher + RANSAC visual localization worker for HVPS."""

from __future__ import annotations

import argparse
import base64
import json
import math
from pathlib import Path
from typing import Any

import cv2
import numpy as np

from geometric_verification import verify_homography
from importer import build_cache, extract_sift, resize_gray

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
    gps_filter: bool = True,
    debug: bool = False,
) -> dict[str, Any]:
    """Match a query JPEG against cached landmark ORB descriptors."""
    meta_path = cache_path.with_suffix(".meta.json")
    if not cache_path.exists() or not meta_path.exists():
        build_cache(manifest_path, cache_path)

    img = resize_gray(query_path)
    if img is None:
        return {"status": "invalid_input", "error": "Unreadable image"}

    q_pts, q_des = extract_sift(img)
    if len(q_des) < MIN_GOOD_MATCHES:
        if debug:
            return {"status": "no_match", "diagnostics": {"queryKeypoints": int(len(q_des)), "candidateCount": 0, "rawMatches": 0, "goodMatches": 0, "inliers": 0, "inlierRatio": 0.0, "confidence": 0.0, "gpsFilteringEnabled": gps_filter, "rejectionReason": "insufficient_query_keypoints"}}
        return {"status": "no_match"}

    meta = json.loads(meta_path.read_text(encoding="utf-8"))
    landmarks = filter_candidates(meta.get("landmarks", []), lat if gps_filter else None, lon if gps_filter else None, accuracy_m)
    if not landmarks:
        if debug:
            return {"status": "no_match", "diagnostics": {"queryKeypoints": int(len(q_des)), "candidateCount": 0, "rawMatches": 0, "goodMatches": 0, "inliers": 0, "inlierRatio": 0.0, "confidence": 0.0, "gpsFilteringEnabled": gps_filter, "rejectionReason": "no_candidates"}}
        return {"status": "no_match"}

    bf = cv2.BFMatcher(cv2.NORM_L2)
    best: dict[str, Any] | None = None
    best_vis_data: dict[str, Any] | None = None
    max_raw_matches = 0
    max_good_matches = 0
    max_inliers = 0
    last_rejection = "no_candidate_refs"

    with np.load(str(cache_path)) as cache:
        for lm, gps_score in landmarks:
            for key_prefix in lm.get("refKeys", []):
                r_pts = cache[f"{key_prefix}__pts"]
                r_des = cache[f"{key_prefix}__des"]
                if len(r_des) < 2:
                    continue

                knn = bf.knnMatch(q_des, r_des, k=2)
                max_raw_matches = max(max_raw_matches, len(knn))
                good = [m for pair in knn if len(pair) == 2 and pair[0].distance < RATIO_THRESH * pair[1].distance for m in [pair[0]]]
                max_good_matches = max(max_good_matches, len(good))
                if len(good) < MIN_GOOD_MATCHES:
                    last_rejection = "insufficient_good_matches"
                    continue

                src_pts = np.float32([q_pts[m.queryIdx] for m in good]).reshape(-1, 1, 2)
                dst_pts = np.float32([r_pts[m.trainIdx] for m in good]).reshape(-1, 1, 2)
                geo = verify_homography(src_pts, dst_pts, img.shape[:2], len(good), RANSAC_REPROJ_THRESH, MIN_INLIERS)
                max_inliers = max(max_inliers, geo.inliers)
                if not geo.valid:
                    last_rejection = geo.rejectionReason
                    continue

                inliers = geo.inliers
                inlier_mask = geo.inlierMask
                inlier_ratio = geo.inlierRatio
                spatial_spread = geo.spatialCoverage
                confidence = min(1.0, 0.45 * min(inliers / 40.0, 1.0) + 0.25 * inlier_ratio + 0.15 * min(spatial_spread / 0.25, 1.0) + 0.15 * gps_score)
                if confidence < 0.35:
                    last_rejection = "low_confidence"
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
                    if debug:
                        best_vis_data = {
                            "landmarkId": lm["id"],
                            "key_prefix": key_prefix,
                            "good": good,
                            "inlier_mask": inlier_mask,
                            "q_pts": q_pts,
                            "r_pts": r_pts,
                            "confidence": round(confidence, 4),
                            "inlierRatio": round(inlier_ratio, 4),
                        }

    if best is None:
        if debug:
            return {
                "status": "no_match",
                "diagnostics": {
                    "queryKeypoints": int(len(q_des)),
                    "candidateCount": len(landmarks),
                    "rawMatches": max_raw_matches,
                    "goodMatches": max_good_matches,
                    "inliers": max_inliers,
                    "inlierRatio": round(max_inliers / max(max_good_matches, 1), 4) if max_good_matches else 0.0,
                    "confidence": 0.0,
                    "gpsFilteringEnabled": gps_filter,
                    "rejectionReason": last_rejection,
                },
            }
        return {"status": "no_match"}
    best.pop("_confidence", None)
    if debug and best_vis_data is not None:
        diag: dict[str, Any] = {
            "queryKeypoints": int(len(q_des)),
            "candidateCount": len(landmarks),
            "rawMatches": max_raw_matches,
            "goodMatches": len(best_vis_data["good"]),
            "inliers": int(best["inliers"]),
            "inlierRatio": best_vis_data["inlierRatio"],
            "confidence": best_vis_data["confidence"],
            "gpsFilteringEnabled": gps_filter,
        }
        # Render side-by-side match visualization if reference image is available
        raw_manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        lm_list = raw_manifest.get("landmarks", []) if isinstance(raw_manifest, dict) else raw_manifest
        ref_rel = None
        lm_idx_str = best_vis_data["key_prefix"].split("__")[-1]
        for entry in lm_list:
            if str(entry.get("id")) == best_vis_data["landmarkId"]:
                refs = entry.get("referenceImages", [])
                if int(lm_idx_str) < len(refs):
                    ref_rel = refs[int(lm_idx_str)]
                break
        if ref_rel:
            ref_img = resize_gray((manifest_path.parent / ref_rel).resolve())
            if ref_img is not None:
                kp_q = [cv2.KeyPoint(float(p[0]), float(p[1]), 1) for p in best_vis_data["q_pts"]]
                kp_r = [cv2.KeyPoint(float(p[0]), float(p[1]), 1) for p in best_vis_data["r_pts"]]
                inlier_matches = [m for m, keep in zip(best_vis_data["good"], best_vis_data["inlier_mask"]) if keep]
                vis = cv2.drawMatches(img, kp_q, ref_img, kp_r, inlier_matches, None, flags=cv2.DrawMatchesFlags_NOT_DRAW_SINGLE_POINTS)
                ok, buf = cv2.imencode(".jpg", vis, [cv2.IMWRITE_JPEG_QUALITY, 80])
                if ok:
                    diag["matchVisBase64"] = base64.b64encode(buf.tobytes()).decode("ascii")
        best["diagnostics"] = diag
    return best


def main() -> None:
    parser = argparse.ArgumentParser(description="Match query image against cached landmarks.")
    parser.add_argument("--image", required=True, type=Path)
    parser.add_argument("--manifest", required=True, type=Path)
    parser.add_argument("--cache", required=True, type=Path)
    parser.add_argument("--lat", type=float, default=None)
    parser.add_argument("--lon", type=float, default=None)
    parser.add_argument("--accuracy", type=float, default=None)
    parser.add_argument("--no-gps-filter", action="store_true")
    parser.add_argument("--debug", action="store_true")
    args = parser.parse_args()

    result = match_query(
        args.image,
        args.manifest,
        args.cache,
        lat=args.lat,
        lon=args.lon,
        accuracy_m=args.accuracy,
        gps_filter=not args.no_gps_filter,
        debug=args.debug,
    )
    print(json.dumps(result))


if __name__ == "__main__":
    main()
