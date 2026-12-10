"""Mathematically justified geometric verification for planar homographies."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

import cv2
import numpy as np


@dataclass
class GeoResult:
    valid: bool
    inliers: int
    inlierRatio: float
    meanReprojErrorPx: float
    spatialCoverage: float
    refSpatialCoverage: float
    boundaryValid: bool
    rejectionReason: str
    homography: np.ndarray | None
    inlierMask: np.ndarray | None


def _is_convex_quad(pts: np.ndarray) -> bool:
    """Check if 4 ordered 2D points form a convex, non-degenerate quadrilateral."""
    if pts.shape != (4, 2):
        return False
    cross_signs = []
    for i in range(4):
        p0 = pts[i]
        p1 = pts[(i + 1) % 4]
        p2 = pts[(i + 2) % 4]
        v1 = p1 - p0
        v2 = p2 - p1
        cross = float(v1[0] * v2[1] - v1[1] * v2[0])
        if abs(cross) < 1e-3:
            return False
        cross_signs.append(cross > 0)
    return all(cross_signs) or not any(cross_signs)


def verify_homography(
    src_pts: np.ndarray,
    dst_pts: np.ndarray,
    img_shape: tuple[int, int],
    good_count: int,
    reproj_thresh: float = 5.0,
    min_inliers: int = 12,
    ref_shape: tuple[int, int] | None = None,
) -> GeoResult:
    """Verify planar correspondence using RANSAC, reprojection error, query+ref coverage, and corner convexity."""
    H, mask = cv2.findHomography(src_pts, dst_pts, cv2.RANSAC, reproj_thresh)
    if H is None or mask is None:
        return GeoResult(False, 0, 0.0, 0.0, 0.0, 0.0, False, "homography_failed", None, None)

    inlier_mask = mask.ravel().astype(bool)
    inliers = int(inlier_mask.sum())
    inlier_ratio = inliers / max(good_count, 1)
    if inliers < min_inliers:
        return GeoResult(False, inliers, inlier_ratio, 0.0, 0.0, 0.0, False, "insufficient_inliers", H, inlier_mask)

    inlier_src = src_pts[inlier_mask]
    inlier_dst = dst_pts[inlier_mask]
    projected = cv2.perspectiveTransform(inlier_src, H)
    errors = np.linalg.norm(projected.reshape(-1, 2) - inlier_dst.reshape(-1, 2), axis=1)
    mean_err = float(np.mean(errors)) if len(errors) else 0.0

    pts_2d = inlier_src.reshape(-1, 2)
    span_x = float(pts_2d[:, 0].max() - pts_2d[:, 0].min()) / max(img_shape[1], 1)
    span_y = float(pts_2d[:, 1].max() - pts_2d[:, 1].min()) / max(img_shape[0], 1)
    spatial_cov = span_x * span_y

    r_h, r_w = (ref_shape[:2] if ref_shape is not None else img_shape[:2])
    dst_2d = inlier_dst.reshape(-1, 2)
    r_span_x = float(dst_2d[:, 0].max() - dst_2d[:, 0].min()) / max(r_w, 1)
    r_span_y = float(dst_2d[:, 1].max() - dst_2d[:, 1].min()) / max(r_h, 1)
    ref_cov = r_span_x * r_span_y

    min_ref_cov = 0.018 if inliers >= 18 else 0.04
    if spatial_cov < 0.04 or ref_cov < min_ref_cov:
        return GeoResult(False, inliers, inlier_ratio, mean_err, spatial_cov, ref_cov, False, "low_spatial_spread", H, inlier_mask)

    h_img, w_img = img_shape[:2]
    corners = np.float32([[0, 0], [w_img, 0], [w_img, h_img], [0, h_img]]).reshape(-1, 1, 2)
    proj_corners = cv2.perspectiveTransform(corners, H).reshape(4, 2)
    boundary_valid = _is_convex_quad(proj_corners)
    if not boundary_valid:
        return GeoResult(False, inliers, inlier_ratio, mean_err, spatial_cov, ref_cov, False, "invalid_projected_boundary", H, inlier_mask)

    return GeoResult(True, inliers, inlier_ratio, mean_err, spatial_cov, ref_cov, True, "accepted", H, inlier_mask)
