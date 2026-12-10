"""Lightweight CPU-based monocular Visual Odometry using OpenCV."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Literal

import cv2
import numpy as np

TrackingQuality = Literal["good", "degraded", "lost"]


@dataclass
class VOEstimate:
    """Relative pose estimate between consecutive frames (monocular, unit-scale)."""

    valid: bool
    quality: TrackingQuality
    inliers: int
    trackedFeatures: int
    medianFlowPx: float
    rotation: np.ndarray | None
    translationUnit: np.ndarray | None
    scaleKnown: bool = False
    keyframeUpdated: bool = False


class MonocularVO:
    """Shi-Tomasi + Lucas-Kanade + Essential Matrix (RANSAC) visual odometry."""

    def __init__(
        self,
        focal_px: float = 600.0,
        pp: tuple[float, float] = (320.0, 240.0),
        max_corners: int = 150,
        min_features: int = 40,
        min_inliers: int = 12,
    ) -> None:
        self.focal_px = float(focal_px)
        self.pp = (float(pp[0]), float(pp[1]))
        self.max_corners = max_corners
        self.min_features = min_features
        self.min_inliers = min_inliers
        self.prev_gray: np.ndarray | None = None
        self.prev_pts: np.ndarray | None = None
        self.keyframe_gray: np.ndarray | None = None

    def _detect_features(self, gray: np.ndarray) -> np.ndarray:
        pts = cv2.goodFeaturesToTrack(
            gray,
            maxCorners=self.max_corners,
            qualityLevel=0.01,
            minDistance=10,
            blockSize=7,
        )
        if pts is None:
            return np.empty((0, 1, 2), dtype=np.float32)
        return pts.astype(np.float32)

    def reset(self) -> None:
        self.prev_gray = None
        self.prev_pts = None
        self.keyframe_gray = None

    def process_frame(self, frame_gray: np.ndarray) -> VOEstimate:
        """Process a grayscale frame and return relative rotation/unit translation."""
        if frame_gray is None or frame_gray.size == 0:
            return VOEstimate(False, "lost", 0, 0, 0.0, None, None)

        if self.prev_gray is None:
            self.prev_gray = frame_gray
            self.keyframe_gray = frame_gray
            self.prev_pts = self._detect_features(frame_gray)
            count = len(self.prev_pts)
            quality: TrackingQuality = "good" if count >= self.min_features else "lost"
            return VOEstimate(count >= self.min_inliers, quality, count, count, 0.0, np.eye(3), np.zeros((3, 1)), False, True)

        if self.prev_pts is None or len(self.prev_pts) < self.min_inliers:
            self.prev_pts = self._detect_features(self.prev_gray)
            if len(self.prev_pts) < self.min_inliers:
                self.prev_gray = frame_gray
                return VOEstimate(False, "lost", 0, len(self.prev_pts), 0.0, None, None)

        next_pts, status, _ = cv2.calcOpticalFlowPyrLK(
            self.prev_gray,
            frame_gray,
            self.prev_pts,
            None,
            winSize=(21, 21),
            maxLevel=3,
            criteria=(cv2.TERM_CRITERIA_EPS | cv2.TERM_CRITERIA_COUNT, 30, 0.01),
        )
        if next_pts is None or status is None:
            self.prev_gray = frame_gray
            self.prev_pts = self._detect_features(frame_gray)
            return VOEstimate(False, "lost", 0, 0, 0.0, None, None)

        good_mask = status.ravel() == 1
        p0 = self.prev_pts[good_mask].reshape(-1, 2)
        p1 = next_pts[good_mask].reshape(-1, 2)
        tracked = len(p1)

        if tracked < self.min_inliers:
            self.prev_gray = frame_gray
            self.prev_pts = self._detect_features(frame_gray)
            return VOEstimate(False, "lost", 0, tracked, 0.0, None, None)

        flow = np.linalg.norm(p1 - p0, axis=1)
        median_flow = float(np.median(flow)) if len(flow) else 0.0

        # Stationary or near-zero parallax: valid zero-motion without Essential Matrix degeneracy
        if median_flow < 0.25:
            self.prev_gray = frame_gray
            self.prev_pts = p1.reshape(-1, 1, 2)
            return VOEstimate(True, "good", tracked, tracked, median_flow, np.eye(3), np.zeros((3, 1)), False, False)

        E, mask = cv2.findEssentialMat(
            p1, p0, focal=self.focal_px, pp=self.pp, method=cv2.RANSAC, prob=0.999, threshold=1.0
        )
        if E is None or mask is None or E.shape != (3, 3):
            self.prev_gray = frame_gray
            self.prev_pts = self._detect_features(frame_gray)
            return VOEstimate(False, "degraded", 0, tracked, median_flow, None, None)

        inliers, R, t, _ = cv2.recoverPose(E, p1, p0, focal=self.focal_px, pp=self.pp, mask=mask)
        keyframe_updated = False
        if tracked < self.min_features or median_flow > 25.0:
            self.prev_pts = self._detect_features(frame_gray)
            self.keyframe_gray = frame_gray
            keyframe_updated = True
        else:
            self.prev_pts = p1.reshape(-1, 1, 2)

        self.prev_gray = frame_gray
        if inliers < self.min_inliers:
            return VOEstimate(False, "degraded", int(inliers), tracked, median_flow, None, None, False, keyframe_updated)

        quality = "good" if inliers >= self.min_features else "degraded"
        return VOEstimate(True, quality, int(inliers), tracked, median_flow, R, t, False, keyframe_updated)
