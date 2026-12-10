"""Persistent stdio JSON-lines inference worker for HVPS (keeps XFeat/MixVPR loaded)."""

from __future__ import annotations

import contextlib
import json
import sys
import time
from pathlib import Path
from typing import Any

import cv2

from compare_methods import run_method
from importer import load_manifest, resize_gray
from matcher import MIN_INLIERS, match_query
from mixvpr_retriever import get_mixvpr
from xfeat_matcher import get_xfeat, match_xfeat


def main() -> None:
    t_init = time.perf_counter()
    with contextlib.redirect_stdout(sys.stderr):
        get_xfeat()
        get_mixvpr()
    init_ms = round((time.perf_counter() - t_init) * 1000.0, 2)
    sys.stdout.write(json.dumps({"ready": True, "initMs": init_ms}) + "\n")
    sys.stdout.flush()

    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        worker_req_id = None
        try:
            req = json.loads(line)
            worker_req_id = req.get("workerReqId")
            cmd = req.get("cmd")
            with contextlib.redirect_stdout(sys.stderr):
                if cmd == "localize":
                    out = match_query(
                        Path(req["image"]),
                        Path(req["manifest"]),
                        Path(req["cache"]),
                        lat=req.get("lat"),
                        lon=req.get("lon"),
                        accuracy_m=req.get("accuracyM"),
                        gps_filter=req.get("gpsFilter", True),
                        debug=req.get("debug", False),
                        min_radius_m=float(req.get("minRadiusM", 100.0)),
                        adaptive_radius=bool(req.get("adaptiveRadius", True)),
                    )
                    # Availability describes this persistent worker, not only methods
                    # selected for this request. Execution remains a separate field.
                    out["modelAvailability"] = {
                        "sift": hasattr(cv2, "SIFT_create"),
                        "xfeat": get_xfeat()[0] is not None,
                        "mixvpr": get_mixvpr()[0] is not None,
                    }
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
                    out = {"results": results}
                else:
                    out = {"error": "unknown_cmd"}
            if worker_req_id is not None:
                out["workerReqId"] = worker_req_id
            sys.stdout.write(json.dumps(out) + "\n")
        except Exception as exc:
            err_out: dict[str, Any] = {"error": str(exc)}
            if worker_req_id is not None:
                err_out["workerReqId"] = worker_req_id
            sys.stdout.write(json.dumps(err_out) + "\n")
        sys.stdout.flush()


if __name__ == "__main__":
    main()
