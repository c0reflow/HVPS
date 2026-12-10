"""Persistent stdio JSON-lines inference worker for HVPS (keeps XFeat/MixVPR loaded)."""

from __future__ import annotations

import json
import sys
import time
from pathlib import Path
from typing import Any

from compare_methods import run_method
from importer import load_manifest, resize_gray
from matcher import MIN_INLIERS, match_query
from xfeat_matcher import get_xfeat, match_xfeat

import cv2


def main() -> None:
    t_init = time.perf_counter()
    get_xfeat()
    init_ms = round((time.perf_counter() - t_init) * 1000.0, 2)
    sys.stdout.write(json.dumps({"ready": True, "initMs": init_ms}) + "\n")
    sys.stdout.flush()

    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            req = json.loads(line)
            cmd = req.get("cmd")
            if cmd == "localize":
                res = match_query(
                    Path(req["image"]),
                    Path(req["manifest"]),
                    Path(req["cache"]),
                    lat=req.get("lat"),
                    lon=req.get("lon"),
                    accuracy_m=req.get("accuracyM"),
                    gps_filter=req.get("gpsFilter", True),
                    debug=req.get("debug", False),
                )
                sys.stdout.write(json.dumps(res) + "\n")
            elif cmd == "compare":
                q_img = resize_gray(Path(req["image"]))
                landmarks = load_manifest(Path(req["manifest"]))
                methods = [
                    ("ORB + BFMatcher (Baseline)", cv2.ORB_create(nfeatures=1000), cv2.NORM_HAMMING, False),
                    ("SIFT + BFMatcher", cv2.SIFT_create(nfeatures=1000), cv2.NORM_L2, False),
                    ("SIFT + FLANN", cv2.SIFT_create(nfeatures=1000), None, True),
                ]
                results: list[dict[str, Any]] = []
                for name, det, norm, flann in methods:
                    best_res = None
                    for lm in landmarks:
                        for rel in lm.get("referenceImages", []):
                            ref_img = resize_gray((Path(req["manifest"]).parent / rel).resolve())
                            if ref_img is not None:
                                r = run_method(name, q_img, ref_img, str(lm["id"]), det, norm, flann)
                                if best_res is None or r["ransacInliers"] > best_res["ransacInliers"]:
                                    best_res = r
                    if best_res is not None:
                        results.append(best_res)

                best_xf = None
                for lm in landmarks:
                    for rel in lm.get("referenceImages", []):
                        ref_img = resize_gray((Path(req["manifest"]).parent / rel).resolve())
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
                sys.stdout.write(json.dumps({"results": results}) + "\n")
            else:
                sys.stdout.write(json.dumps({"error": "unknown_cmd"}) + "\n")
        except Exception as exc:
            sys.stdout.write(json.dumps({"error": str(exc)}) + "\n")
        sys.stdout.flush()


if __name__ == "__main__":
    main()
