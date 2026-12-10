"""Automated tests and CPU benchmark for HVPS Hybrid Positioning Engine."""

from __future__ import annotations

import json
import time
import unittest

import cv2
import numpy as np

from hybrid_engine import HybridPositioningEngine, PositioningState
from visual_odometry import MonocularVO, VOEstimate


def make_textured_frame(shift_x: float = 0.0, shift_y: float = 0.0) -> np.ndarray:
    rng = np.random.default_rng(42)
    img = np.full((480, 640), 220, dtype=np.uint8)
    for _ in range(80):
        x = int(rng.integers(30, 600) + shift_x)
        y = int(rng.integers(30, 440) + shift_y)
        cv2.circle(img, (x, y), int(rng.integers(5, 20)), int(rng.integers(10, 150)), 2)
    return img


class TestHybridPositioning(unittest.TestCase):
    def test_gps_noise_rejection(self) -> None:
        eng = HybridPositioningEngine()
        self.assertTrue(eng.on_gps(23.7301, 90.4201, 10.0, 1000))
        self.assertFalse(eng.on_gps(23.7302, 90.4202, 150.0, 2000))  # >100m accuracy rejected
        self.assertFalse(eng.on_gps(23.7400, 90.4300, 40.0, 2500))  # >15m/s jump rejected

    def test_stationary_device_no_drift(self) -> None:
        eng = HybridPositioningEngine()
        eng.on_server_localization(23.7301, 90.4201, 10.0, 1000)
        est0 = eng.estimate()
        eng.on_imu_step(90.0, 0.0, 9.81, 0.0, 2000)
        est1 = eng.estimate()
        self.assertEqual(est0.lat, est1.lat)
        self.assertEqual(est0.lon, est1.lon)
        self.assertEqual(est1.driftMeters, 0.0)

    def test_timestamp_inconsistency_rejected(self) -> None:
        eng = HybridPositioningEngine()
        self.assertTrue(eng.on_gps(23.7301, 90.4201, 10.0, 2000))
        self.assertFalse(eng.on_gps(23.7302, 90.4202, 10.0, 1500))
        self.assertFalse(eng.on_imu_step(0.0, 0.7, 10.5, 0.0, 1500))

    def test_sensor_drift_and_relocalization(self) -> None:
        eng = HybridPositioningEngine(max_uncertainty_m=15.0)
        eng.on_server_localization(23.7301, 90.4201, 10.0, 1000)
        for i in range(60):
            eng.on_imu_step(45.0, 0.7, 11.0, 0.0, 2000 + i * 500)
        self.assertEqual(eng.estimate().state, PositioningState.RELOCALIZING)
        eng.on_server_localization(23.7305, 90.4205, 8.0, 40000)
        self.assertEqual(eng.estimate().state, PositioningState.HYBRID_TRACKING)
        self.assertEqual(eng.estimate().driftMeters, 0.0)

    def test_offline_fallback(self) -> None:
        eng = HybridPositioningEngine()
        eng.on_server_localization(23.7301, 90.4201, 10.0, 1000)
        eng.set_offline(True)
        self.assertEqual(eng.estimate().state, PositioningState.OFFLINE_TRACKING)

    def test_vo_insufficient_features_and_scale_ambiguity(self) -> None:
        vo = MonocularVO()
        f1 = make_textured_frame(0, 0)
        f2 = make_textured_frame(6, 2)
        est1 = vo.process_frame(f1)
        est2 = vo.process_frame(f2)
        self.assertTrue(est1.valid)
        self.assertFalse(est2.scaleKnown)

        blank = np.full((480, 640), 128, dtype=np.uint8)
        vo.process_frame(blank)
        est_lost = vo.process_frame(blank)
        self.assertEqual(est_lost.quality, "lost")
        self.assertFalse(est_lost.valid)

    def test_tracking_loss_and_recovery(self) -> None:
        eng = HybridPositioningEngine()
        eng.on_server_localization(23.7301, 90.4201, 10.0, 1000)
        lost_vo = VOEstimate(False, "lost", 0, 0, 0.0, None, None)
        for i in range(3):
            eng.on_visual_odometry(lost_vo, 2000 + i * 100)
        self.assertEqual(eng.estimate().state, PositioningState.RELOCALIZING)
        good_vo = VOEstimate(True, "good", 40, 60, 3.0, np.eye(3), np.zeros((3, 1)))
        eng.on_visual_odometry(good_vo, 2500)
        self.assertEqual(eng.estimate().state, PositioningState.HYBRID_TRACKING)


if __name__ == "__main__":
    vo = MonocularVO()
    f1 = make_textured_frame(0, 0)
    f2 = make_textured_frame(5, 1)
    vo.process_frame(f1)
    t0 = time.perf_counter()
    for _ in range(10):
        vo.process_frame(f2)
    avg_ms = round(((time.perf_counter() - t0) / 10) * 1000.0, 2)
    print(json.dumps({"voAvgFrameMs": avg_ms}))
    unittest.main()
