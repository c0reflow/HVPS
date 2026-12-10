"""Comparative visual recognition benchmark (ORB, SIFT+BF, AKAZE+BF, SIFT+FLANN)."""

from __future__ import annotations

import argparse
import base64
import json
import time
from pathlib import Path
from typing import Any

import cv2
import numpy as np

from geometric_verification import verify_homography
from importer import load_manifest, resize_gray
from matcher import MIN_GOOD_MATCHES, MIN_INLIERS, RANSAC_REPROJ_THRESH, RATIO_THRESH
from xfeat_matcher import match_xfeat


def run_method(
    name: str,
    q_img: np.ndarray,
    ref_img: np.ndarray,
    landmark_id: str,
    detector: Any,
    norm_type: int | None,
    use_flann: bool = False,
) -> dict[str, Any]:
    t0 = time.perf_counter()
    kp_q, des_q = detector.detectAndCompute(q_img, None)
    kp_r, des_r = detector.detectAndCompute(ref_img, None)

    q_count = len(kp_q) if kp_q is not None else 0
    r_count = len(kp_r) if kp_r is not None else 0

    if des_q is None or des_r is None or q_count < 2 or r_count < 2:
        return {
            "method": name,
            "landmarkId": landmark_id,
            "queryKeypoints": q_count,
            "refKeypoints": r_count,
            "goodMatches": 0,
            "ransacInliers": 0,
            "inlierRatio": 0.0,
            "homography": None,
            "homographyValidation": {"det2x2": None, "validDetRange": False},
            "rejectionReason": "insufficient_keypoints",
            "latencyMs": round((time.perf_counter() - t0) * 1000.0, 2),
            "matchVisBase64": None,
        }

    if use_flann:
        des_q_f = np.float32(des_q)
        des_r_f = np.float32(des_r)
        flann = cv2.FlannBasedMatcher({"algorithm": 1, "trees": 5}, {"checks": 50})
        knn = flann.knnMatch(des_q_f, des_r_f, k=2)
    else:
        bf = cv2.BFMatcher(norm_type)
        knn = bf.knnMatch(des_q, des_r, k=2)

    good = [p[0] for p in knn if len(p) == 2 and p[0].distance < RATIO_THRESH * p[1].distance]
    if len(good) < MIN_GOOD_MATCHES:
        return {
            "method": name,
            "landmarkId": landmark_id,
            "queryKeypoints": q_count,
            "refKeypoints": r_count,
            "goodMatches": len(good),
            "ransacInliers": 0,
            "inlierRatio": 0.0,
            "homography": None,
            "homographyValidation": {"det2x2": None, "validDetRange": False},
            "rejectionReason": "insufficient_good_matches",
            "latencyMs": round((time.perf_counter() - t0) * 1000.0, 2),
            "matchVisBase64": None,
        }

    src_pts = np.float32([kp_q[m.queryIdx].pt for m in good]).reshape(-1, 1, 2)
    dst_pts = np.float32([kp_r[m.trainIdx].pt for m in good]).reshape(-1, 1, 2)
    geo = verify_homography(src_pts, dst_pts, q_img.shape[:2], len(good), RANSAC_REPROJ_THRESH, MIN_INLIERS, ref_shape=ref_img.shape[:2])

    if geo.homography is None or geo.inlierMask is None:
        return {
            "method": name,
            "landmarkId": landmark_id,
            "queryKeypoints": q_count,
            "refKeypoints": r_count,
            "goodMatches": len(good),
            "ransacInliers": 0,
            "inlierRatio": 0.0,
            "homography": None,
            "homographyValidation": {"boundaryValid": False, "meanReprojErrorPx": 0.0, "spatialCoverage": 0.0, "refSpatialCoverage": 0.0},
            "rejectionReason": geo.rejectionReason,
            "latencyMs": round((time.perf_counter() - t0) * 1000.0, 2),
            "matchVisBase64": None,
        }

    inlier_matches = [m for m, keep in zip(good, geo.inlierMask) if keep]
    vis_matches = inlier_matches if inlier_matches else good[:30]
    vis = cv2.drawMatches(q_img, kp_q, ref_img, kp_r, vis_matches, None, flags=cv2.DrawMatchesFlags_NOT_DRAW_SINGLE_POINTS)
    ok, buf = cv2.imencode(".jpg", vis, [cv2.IMWRITE_JPEG_QUALITY, 80])
    vis_b64 = base64.b64encode(buf.tobytes()).decode("ascii") if ok else None

    return {
        "method": name,
        "landmarkId": landmark_id,
        "queryKeypoints": q_count,
        "refKeypoints": r_count,
        "goodMatches": len(good),
        "ransacInliers": geo.inliers,
        "inlierRatio": round(geo.inlierRatio, 4),
        "homography": [[round(float(v), 5) for v in row] for row in geo.homography],
        "homographyValidation": {
            "boundaryValid": geo.boundaryValid,
            "meanReprojErrorPx": round(geo.meanReprojErrorPx, 3),
            "spatialCoverage": round(geo.spatialCoverage, 4),
            "refSpatialCoverage": round(geo.refSpatialCoverage, 4),
        },
        "rejectionReason": geo.rejectionReason,
        "latencyMs": round((time.perf_counter() - t0) * 1000.0, 2),
        "matchVisBase64": vis_b64,
    }


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--image", required=True, type=Path)
    parser.add_argument("--manifest", required=True, type=Path)
    args = parser.parse_args()

    q_img = resize_gray(args.image)
    if q_img is None:
        print(json.dumps({"error": "Unreadable query image"}))
        return

    landmarks = load_manifest(args.manifest)
    if not landmarks:
        print(json.dumps({"error": "No landmarks in manifest"}))
        return

    methods = [
        ("ORB + BFMatcher (Baseline)", cv2.ORB_create(nfeatures=1000), cv2.NORM_HAMMING, False),
        ("SIFT + BFMatcher", cv2.SIFT_create(nfeatures=1000), cv2.NORM_L2, False),
        ("AKAZE + BFMatcher", cv2.AKAZE_create() if hasattr(cv2, "AKAZE_create") else None, cv2.NORM_HAMMING, False),
        ("SIFT + FLANN", cv2.SIFT_create(nfeatures=1000), None, True),
    ]

    results = []
    for name, det, norm, flann in methods:
        if det is None:
            results.append({
                "method": name,
                "landmarkId": str(landmarks[0]["id"]),
                "queryKeypoints": 0,
                "refKeypoints": 0,
                "goodMatches": 0,
                "ransacInliers": 0,
                "inlierRatio": 0.0,
                "homography": None,
                "homographyValidation": {"det2x2": None, "validDetRange": False},
                "rejectionReason": "unavailable_in_opencv_build",
                "latencyMs": 0.0,
                "matchVisBase64": None,
            })
            continue
        best_res = None
        for lm in landmarks:
            for rel in lm.get("referenceImages", []):
                ref_img = resize_gray((args.manifest.parent / rel).resolve())
                if ref_img is None:
                    continue
                res = run_method(name, q_img, ref_img, str(lm["id"]), det, norm, flann)
                if best_res is None or res["ransacInliers"] > best_res["ransacInliers"]:
                    best_res = res
        if best_res is not None:
            results.append(best_res)

    # XFeat learned local matcher
    best_xf = None
    for lm in landmarks:
        for rel in lm.get("referenceImages", []):
            ref_img = resize_gray((args.manifest.parent / rel).resolve())
            if ref_img is None:
                continue
            t0 = time.perf_counter()
            xf = match_xfeat(q_img, ref_img, min_inliers=MIN_INLIERS)
            ms = round((time.perf_counter() - t0) * 1000.0, 2)
            entry = {
                "method": "XFeat (Learned Local)",
                "landmarkId": str(lm["id"]),
                "queryKeypoints": 1000 if xf.get("available") else 0,
                "refKeypoints": 1000 if xf.get("available") else 0,
                "goodMatches": xf.get("goodMatches", 0),
                "ransacInliers": xf.get("inliers", 0),
                "inlierRatio": xf.get("inlierRatio", 0.0),
                "homography": xf.get("homography"),
                "homographyValidation": {
                    "boundaryValid": xf.get("boundaryValid", False),
                    "meanReprojErrorPx": xf.get("meanReprojErrorPx", 0.0),
                    "spatialCoverage": xf.get("spatialCoverage", 0.0),
                    "refSpatialCoverage": xf.get("refSpatialCoverage", 0.0),
                },
                "rejectionReason": xf.get("rejectionReason", "unknown"),
                "latencyMs": ms,
                "matchVisBase64": None,
            }
            if best_xf is None or entry["ransacInliers"] > best_xf["ransacInliers"]:
                best_xf = entry
    if best_xf is not None:
        results.append(best_xf)

    print(json.dumps({"results": results}))


if __name__ == "__main__":
    main()
