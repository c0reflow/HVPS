"""CPU-based ORB + BFMatcher + RANSAC visual localization worker for HVPS."""

from __future__ import annotations

import argparse
import base64
import json
import math
import os
from pathlib import Path
from typing import Any

import cv2
import numpy as np

from geometric_verification import verify_homography
from importer import build_cache, extract_sift, resize_gray
from mixvpr_retriever import get_mixvpr, retrieve_top_k
from xfeat_matcher import get_xfeat, match_xfeat

MIN_GOOD_MATCHES = 10
MIN_INLIERS = 20
RATIO_THRESH = 0.75
RANSAC_REPROJ_THRESH = 5.0
VISUAL_WEIGHT = float(os.environ.get("HVPS_VISUAL_WEIGHT", "0.65"))
GPS_WEIGHT = float(os.environ.get("HVPS_GPS_WEIGHT", "0.35"))


def haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Great-circle distance in meters between two WGS84 coordinates."""
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.atan2(math.sqrt(a), math.sqrt(1 - a))


def compute_search_radius(
    accuracy_m: float | None,
    min_radius_m: float = 100.0,
    adaptive: bool = True,
) -> float:
    """Compute initial search radius: R = max(min_radius_m, 2 * gpsAccuracy)."""
    if not adaptive or accuracy_m is None:
        return float(min_radius_m)
    return max(float(min_radius_m), 2.0 * float(accuracy_m))


def landmark_distance_m(lm: dict[str, Any], lat: float, lon: float) -> float:
    """Haversine distance preferring camera coordinates when available."""
    ref_lat = float(lm.get("cameraLat", lm["lat"]))
    ref_lon = float(lm.get("cameraLon", lm["lon"]))
    return haversine_m(lat, lon, ref_lat, ref_lon)


def filter_candidates(
    landmarks: list[dict[str, Any]],
    lat: float | None,
    lon: float | None,
    radius_m: float,
) -> tuple[list[tuple[dict[str, Any], float, float]], list[dict[str, Any]]]:
    """Filter and rank landmarks within radius_m + uncertaintyM."""
    if lat is None or lon is None:
        return [(lm, 1.0, 0.0) for lm in landmarks], []
    scored: list[tuple[dict[str, Any], float, float]] = []
    distances: list[dict[str, Any]] = []
    for lm in landmarks:
        dist = landmark_distance_m(lm, lat, lon)
        unc = float(lm.get("uncertaintyM", 15.0))
        distances.append({"landmarkId": lm["id"], "distanceM": round(dist, 1)})
        if dist <= radius_m:
            gps_score = max(0.2, 1.0 - (dist / ((radius_m + unc) * 1.25)))
            scored.append((lm, gps_score, dist))
    scored.sort(key=lambda item: item[2])
    distances.sort(key=lambda item: item["distanceM"])
    return scored, distances


def match_query(
    query_path: Path,
    manifest_path: Path,
    cache_path: Path,
    lat: float | None = None,
    lon: float | None = None,
    accuracy_m: float | None = None,
    gps_filter: bool = True,
    debug: bool = False,
    min_radius_m: float = 100.0,
    adaptive_radius: bool = True,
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
        out_low = {
            "status": "no_match",
            "decisionState": "NO_MATCH",
            "gpsConflict": False,
            "searchRadiusM": 0.0,
            "candidateCount": 0,
            "algorithmsExecuted": ["sift_bfmatcher"],
            "modelAvailability": {"sift": True, "xfeat": False, "mixvpr": False},
            "rejectionReason": "insufficient_query_keypoints",
        }
        if debug:
            out_low["diagnostics"] = {"queryKeypoints": int(len(q_des)), "candidateCount": 0, "rawMatches": 0, "goodMatches": 0, "inliers": 0, "inlierRatio": 0.0, "confidence": 0.0, "gpsFilteringEnabled": gps_filter, "decisionState": "NO_MATCH", "rejectionReason": "insufficient_query_keypoints"}
        return out_low

    meta = json.loads(meta_path.read_text(encoding="utf-8"))
    all_landmarks = meta.get("landmarks", [])
    model_availability = {
        "sift": True,
        "xfeat": True,
        "mixvpr": False,
    }
    algorithms_executed: list[str] = []
    use_gps = gps_filter and lat is not None and lon is not None
    if use_gps:
        algorithms_executed.append("gps_adaptive_filter")
    initial_radius = compute_search_radius(accuracy_m, min_radius_m, adaptive_radius) if use_gps else 0.0
    radii = (sorted({initial_radius, max(initial_radius, 250.0), max(initial_radius, 500.0)})
             if adaptive_radius else [initial_radius]) if use_gps else [0.0]
    active_radius = initial_radius

    if not all_landmarks:
        res_empty: dict[str, Any] = {
            "status": "no_match",
            "decisionState": "INSUFFICIENT_REFERENCE_DATA",
            "gpsConflict": False,
            "searchRadiusM": round(active_radius, 1),
            "candidateCount": 0,
            "algorithmsExecuted": algorithms_executed,
            "modelAvailability": model_availability,
            "rejectionReason": "insufficient_reference_data",
        }
        return res_empty

    bf = cv2.BFMatcher(cv2.NORM_L2)
    best: dict[str, Any] | None = None
    second_best_conf: float = 0.0
    best_vis_data: dict[str, Any] | None = None
    max_raw_matches = 0
    max_good_matches = 0
    max_inliers = 0
    last_rejection = "no_candidate_refs"
    evaluated_keys: set[str] = set()
    reference_scores: list[dict[str, Any]] = []
    weak_candidate: dict[str, Any] | None = None
    lm_visual_agg: dict[str, dict[str, Any]] = {}
    expansion_history: list[dict[str, Any]] = []
    candidate_distances: list[dict[str, Any]] = []
    filtered_count = len(all_landmarks)
    active_radius = initial_radius

    with np.load(str(cache_path)) as cache:
        for step_idx, radius_m in enumerate(radii):
            active_radius = radius_m
            if use_gps:
                candidates, candidate_distances = filter_candidates(all_landmarks, lat, lon, radius_m)
                filtered_count = len(candidates)
                expansion_history.append({"radiusM": round(radius_m, 1), "candidates": len(candidates)})
            else:
                candidates = [(lm, 1.0, 0.0) for lm in all_landmarks]

            for lm, gps_score, dist_m in candidates:
                for key_prefix in lm.get("refKeys", []):
                    if key_prefix in evaluated_keys:
                        continue
                    evaluated_keys.add(key_prefix)
                    r_pts = cache[f"{key_prefix}__pts"]
                    r_des = cache[f"{key_prefix}__des"]
                    if len(r_des) < 2:
                        continue

                    knn = bf.knnMatch(q_des, r_des, k=2)
                    if "sift_bfmatcher" not in algorithms_executed:
                        algorithms_executed.append("sift_bfmatcher")
                    max_raw_matches = max(max_raw_matches, len(knn))
                    good = [m for pair in knn if len(pair) == 2 and pair[0].distance < RATIO_THRESH * pair[1].distance for m in [pair[0]]]
                    max_good_matches = max(max_good_matches, len(good))

                    geo = None
                    if len(good) >= MIN_GOOD_MATCHES:
                        src_pts = np.float32([q_pts[m.queryIdx] for m in good]).reshape(-1, 1, 2)
                        dst_pts = np.float32([r_pts[m.trainIdx] for m in good]).reshape(-1, 1, 2)
                        geo = verify_homography(src_pts, dst_pts, img.shape[:2], len(good), RANSAC_REPROJ_THRESH, MIN_INLIERS)
                        if "geometric_verification" not in algorithms_executed:
                            algorithms_executed.append("geometric_verification")
                        max_inliers = max(max_inliers, geo.inliers)

                    # XFeat learned local verification / fallback
                    # Always run XFeat when SIFT fails OR when SIFT match is borderline (ref_cov < 0.06 or inliers < 35)
                    xfeat_res = None
                    need_xfeat = (geo is None or not geo.valid or geo.refSpatialCoverage < 0.06 or geo.inliers < 35)
                    if need_xfeat:
                        xfeat_model, _ = get_xfeat()
                        model_availability["xfeat"] = xfeat_model is not None
                        if xfeat_model is not None:
                            raw_manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
                            lm_list = raw_manifest.get("landmarks", []) if isinstance(raw_manifest, dict) else raw_manifest
                            lm_idx_str = key_prefix.split("__")[-1]
                            for entry in lm_list:
                                if str(entry.get("id")) == str(lm["id"]):
                                    refs = entry.get("referenceImages", [])
                                    if int(lm_idx_str) < len(refs):
                                        ref_img = resize_gray((manifest_path.parent / refs[int(lm_idx_str)]).resolve())
                                        if ref_img is not None:
                                            xfeat_res = match_xfeat(img, ref_img, min_inliers=MIN_INLIERS)
                                            if xfeat_res.get("available") and "xfeat" not in algorithms_executed:
                                                algorithms_executed.append("xfeat")
                                    break

                    if geo is not None and geo.valid:
                        if need_xfeat and xfeat_res is not None and not xfeat_res.get("valid"):
                            last_rejection = "xfeat_disagreed"
                            continue
                        inliers = geo.inliers
                        inlier_mask = geo.inlierMask
                        inlier_ratio = geo.inlierRatio
                        spatial_spread = geo.spatialCoverage
                    elif xfeat_res is not None and xfeat_res.get("valid"):
                        inliers = int(xfeat_res["inliers"])
                        inlier_mask = None
                        inlier_ratio = float(xfeat_res["inlierRatio"])
                        spatial_spread = float(xfeat_res["spatialCoverage"])
                    else:
                        last_rejection = (xfeat_res.get("rejectionReason") if xfeat_res else None) or (geo.rejectionReason if geo else "insufficient_good_matches")
                        if debug:
                            reference_scores.append({
                                "landmarkId": lm["id"],
                                "referenceId": key_prefix,
                                "siftGoodMatches": len(good),
                                "siftInliers": geo.inliers if geo else 0,
                                "xfeatInliers": int(xfeat_res.get("inliers", 0)) if xfeat_res else 0,
                                "rejectionReason": last_rejection,
                            })
                        x_inl = int(xfeat_res.get("inliers", 0)) if xfeat_res else 0
                        s_inl = geo.inliers if geo else 0
                        local_vis = min(1.0, max(s_inl, x_inl) / 35.0) if max(s_inl, x_inl) > 0 else min(0.35, len(good) / 35.0)
                        agg = lm_visual_agg.setdefault(str(lm["id"]), {"lm": lm, "gpsScore": gps_score, "localVisual": 0.0, "mixvpr": 0.0})
                        agg["localVisual"] = max(agg["localVisual"], local_vis)
                        agg["gpsScore"] = max(agg["gpsScore"], gps_score)
                        if use_gps and dist_m <= active_radius and (x_inl >= 8 or len(good) >= 8):
                            w_score = min(0.45, 0.20 * min(max(x_inl, len(good)) / 20.0, 1.0) + 0.25 * gps_score)
                            if weak_candidate is None or w_score > weak_candidate["confidence"]:
                                weak_candidate = {
                                    "landmarkId": lm["id"],
                                    "label": lm["label"],
                                    "vicinity": {"lat": lm["lat"], "lon": lm["lon"]},
                                    "uncertaintyM": round(float(lm.get("uncertaintyM", 15.0)) * 1.5, 1),
                                    "confidence": round(w_score, 4),
                                    "gpsScore": round(gps_score, 4),
                                }
                        continue
                    visual_score = min(1.0, 0.50 * min(inliers / 40.0, 1.0) + 0.30 * inlier_ratio + 0.20 * min(spatial_spread / 0.25, 1.0))
                    confidence = (VISUAL_WEIGHT * visual_score + GPS_WEIGHT * gps_score) if use_gps else visual_score
                    if confidence < 0.35:
                        last_rejection = "low_confidence"
                        continue

                    gps_conflict = use_gps and dist_m > (initial_radius + float(lm.get("uncertaintyM", 15.0)))
                    uncertainty = round(float(lm["uncertaintyM"]) * (1.0 + (1.0 - confidence) * 0.5), 1)
                    if best is None or confidence > best["_confidence"]:
                        if best is not None and best["landmarkId"] != lm["id"]:
                            second_best_conf = max(second_best_conf, best["_confidence"])
                        best = {
                            "_confidence": confidence,
                            "_gpsConflict": gps_conflict,
                            "status": "ok",
                            "decisionState": "GPS_CONFLICT" if gps_conflict else "MATCHED",
                            "source": "visual_vicinity",
                            "landmarkId": lm["id"],
                            "matchedReferenceId": key_prefix,
                            "label": lm.get("label", lm["id"]),
                            "lat": lm["lat"],
                            "lon": lm["lon"],
                            "uncertaintyM": uncertainty,
                            "inliers": inliers,
                            "visualScore": round(visual_score, 4),
                            "gpsScore": round(gps_score, 4),
                            "combinedScore": round(confidence, 4),
                            "gpsConflict": gps_conflict,
                            "searchRadiusM": round(active_radius, 1),
                            "candidateCount": filtered_count,
                            "algorithmsExecuted": algorithms_executed,
                            "modelAvailability": model_availability,
                        }
                    elif best["landmarkId"] != lm["id"]:
                        second_best_conf = max(second_best_conf, confidence)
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
            if best is not None:
                break

        # Bounded global MixVPR retrieval fallback if regional matching failed
        mixvpr_model, _ = get_mixvpr()
        model_availability["mixvpr"] = mixvpr_model is not None
        if best is None and mixvpr_model is not None and (not use_gps or adaptive_radius):
            q_bgr = cv2.imread(str(query_path))
            if q_bgr is not None:
                mv = retrieve_top_k(q_bgr, manifest_path, cache_path, top_k=3)
                if mv.get("available") and "mixvpr" not in algorithms_executed:
                    algorithms_executed.append("mixvpr")
                mv_cands = mv.get("candidates", [])
                for mc in mv_cands:
                    lid = str(mc.get("landmarkId", ""))
                    if lid in lm_visual_agg:
                        lm_visual_agg[lid]["mixvpr"] = max(lm_visual_agg[lid]["mixvpr"], float(mc.get("similarity", 0.0)))
                    else:
                        for lm_entry in all_landmarks:
                            if str(lm_entry["id"]) == lid:
                                lm_visual_agg[lid] = {"lm": lm_entry, "gpsScore": 0.0, "localVisual": 0.0, "mixvpr": float(mc.get("similarity", 0.0))}
                                break
                if mv_cands and weak_candidate is None:
                    top_mv = mv_cands[0]
                    sim = float(top_mv.get("similarity", 0.0))
                    margin = sim - float(mv_cands[1].get("similarity", 0.0)) if len(mv_cands) > 1 else sim
                    if (sim >= 0.55 and margin >= 0.05) or (use_gps and sim >= 0.45):
                        for lm_entry in all_landmarks:
                            if str(lm_entry["id"]) == str(top_mv.get("landmarkId")):
                                weak_candidate = {
                                    "landmarkId": lm_entry["id"],
                                    "label": lm_entry["label"],
                                    "vicinity": {"lat": lm_entry["lat"], "lon": lm_entry["lon"]},
                                    "uncertaintyM": round(float(lm_entry.get("uncertaintyM", 15.0)) * 1.8, 1),
                                    "confidence": round(min(0.49, sim * 0.7), 4),
                                    "gpsScore": 0.0,
                                }
                                break

    def _build_plr() -> tuple[dict[str, Any] | None, list[dict[str, Any]]]:
        w_vis = 0.35
        w_mv = 0.30 if model_availability.get("mixvpr") else 0.0
        w_gps = 0.25 if use_gps else 0.0
        w_tmp = 0.10
        w_sum = w_vis + w_mv + w_gps + w_tmp
        ranked: list[dict[str, Any]] = []
        for lid, item in lm_visual_agg.items():
            lv = float(item["localVisual"])
            mv = float(item["mixvpr"])
            gs = float(item["gpsScore"]) if use_gps else 0.0
            ts = 0.0
            # Never generate a visual suggestion from GPS proximity alone
            if lv < 0.15 and mv < 0.45:
                continue
            r_score = (w_vis * lv + w_mv * mv + w_gps * gs + w_tmp * ts) / w_sum
            strength = "strong" if r_score >= 0.60 else ("moderate" if r_score >= 0.35 else "weak")
            lm_obj = item["lm"]
            ranked.append({
                "landmarkId": lm_obj["id"],
                "label": lm_obj["label"],
                "vicinity": {"lat": lm_obj["lat"], "lon": lm_obj["lon"]},
                "rankingScore": round(r_score, 4),
                "visualScore": round(lv, 4),
                "mixvprSimilarity": round(mv, 4),
                "gpsScore": round(gs, 4),
                "temporalScore": round(ts, 4),
                "evidenceStrength": strength,
                "positionVerified": False,
            })
        ranked.sort(key=lambda x: x["rankingScore"], reverse=True)
        return (ranked[0] if ranked else None), ranked[:5]

    if best is None:
        possible_lm, ranked_cands = _build_plr()
        if weak_candidate is not None:
            out_unc: dict[str, Any] = {
                "status": "no_match",
                "decisionState": "UNCERTAIN",
                "landmarkId": weak_candidate["landmarkId"],
                "label": weak_candidate["label"],
                "vicinity": weak_candidate["vicinity"],
                "uncertaintyM": weak_candidate["uncertaintyM"],
                "confidence": weak_candidate["confidence"],
                "gpsScore": weak_candidate["gpsScore"],
                "gpsConflict": False,
                "searchRadiusM": round(active_radius, 1),
                "candidateCount": filtered_count,
                "algorithmsExecuted": algorithms_executed,
                "modelAvailability": model_availability,
                "rejectionReason": "weak_visual_with_gps_consistency",
                "possibleLandmark": possible_lm,
                "rankedCandidates": ranked_cands,
                "positionVerified": False,
            }
            if debug:
                out_unc["diagnostics"] = {"referenceScores": reference_scores, "decisionState": "UNCERTAIN"}
            return out_unc
        out_no: dict[str, Any] = {
            "status": "no_match",
            "decisionState": "NO_MATCH",
            "gpsConflict": False,
            "searchRadiusM": round(active_radius, 1),
            "candidateCount": filtered_count,
            "algorithmsExecuted": algorithms_executed,
            "modelAvailability": model_availability,
            "rejectionReason": last_rejection,
            "possibleLandmark": possible_lm,
            "rankedCandidates": ranked_cands,
            "positionVerified": False,
        }
        if debug:
            out_no["diagnostics"] = {
                "queryKeypoints": int(len(q_des)),
                "candidateCount": filtered_count,
                "totalCandidates": len(all_landmarks),
                "rawMatches": max_raw_matches,
                "goodMatches": max_good_matches,
                "inliers": max_inliers,
                "inlierRatio": round(max_inliers / max(max_good_matches, 1), 4) if max_good_matches else 0.0,
                "confidence": 0.0,
                "gpsFilteringEnabled": use_gps,
                "minRadiusM": min_radius_m,
                "adaptiveRadius": adaptive_radius,
                "calculatedRadiusM": round(initial_radius, 1),
                "gpsAccuracyM": accuracy_m,
                "candidateDistances": candidate_distances,
                "expansionHistory": expansion_history,
                "decisionState": "NO_MATCH",
                "rejectionReason": last_rejection,
                "referenceScores": reference_scores,
            }
        return out_no
    gps_conflict = bool(best.pop("_gpsConflict", False))
    best_conf = float(best.pop("_confidence", 0.0))
    if second_best_conf > 0.0 and (best_conf - second_best_conf) < 0.08:
        return {
            "status": "no_match",
            "decisionState": "UNCERTAIN",
            "gpsConflict": gps_conflict,
            "searchRadiusM": round(active_radius, 1),
            "candidateCount": filtered_count,
            "algorithmsExecuted": algorithms_executed,
            "modelAvailability": model_availability,
            "rejectionReason": "ambiguous_candidates",
        }
    if debug and best_vis_data is not None:
        diag: dict[str, Any] = {
            "queryKeypoints": int(len(q_des)),
            "candidateCount": filtered_count,
            "totalCandidates": len(all_landmarks),
            "rawMatches": max_raw_matches,
            "goodMatches": len(best_vis_data["good"]),
            "inliers": int(best["inliers"]),
            "inlierRatio": best_vis_data["inlierRatio"],
            "confidence": best_vis_data["confidence"],
            "gpsFilteringEnabled": use_gps,
            "minRadiusM": min_radius_m,
            "adaptiveRadius": adaptive_radius,
            "calculatedRadiusM": round(initial_radius, 1),
            "gpsAccuracyM": accuracy_m,
            "candidateDistances": candidate_distances,
            "expansionHistory": expansion_history,
            "decisionState": "GPS_CONFLICT" if gps_conflict else "MATCHED",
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
    parser.add_argument("--min-radius", type=float, default=100.0)
    parser.add_argument("--no-adaptive-radius", action="store_true")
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
        min_radius_m=args.min_radius,
        adaptive_radius=not args.no_adaptive_radius,
    )
    print(json.dumps(result))


if __name__ == "__main__":
    main()
