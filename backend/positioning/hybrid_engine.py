"""Hybrid Positioning State Machine and Sensor Fusion for HVPS."""

from __future__ import annotations

import math
from dataclasses import dataclass
from enum import Enum
from typing import Literal

from visual_odometry import VOEstimate


class PositioningState(str, Enum):
    INITIALIZING = "INITIALIZING"
    GPS_ONLY = "GPS_ONLY"
    VISUAL_LOCALIZING = "VISUAL_LOCALIZING"
    HYBRID_TRACKING = "HYBRID_TRACKING"
    OFFLINE_TRACKING = "OFFLINE_TRACKING"
    TRACKING_LOST = "TRACKING_LOST"
    RELOCALIZING = "RELOCALIZING"


PositionSource = Literal["gps", "visual_vicinity", "dead_reckoning"]


@dataclass
class PositionEstimate:
    lat: float
    lon: float
    accuracyMeters: float
    source: PositionSource
    state: PositioningState
    headingDeg: float
    timestampMs: int
    driftMeters: float


def haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.atan2(math.sqrt(a), math.sqrt(1 - a))


def offset_wgs84(lat: float, lon: float, north_m: float, east_m: float) -> tuple[float, float]:
    d_lat = north_m / 111320.0
    cos_lat = max(math.cos(math.radians(lat)), 1e-6)
    d_lon = east_m / (111320.0 * cos_lat)
    return lat + d_lat, lon + d_lon


class HybridPositioningEngine:
    """Lightweight 2D complementary/Kalman fusion + state machine."""

    def __init__(self, max_uncertainty_m: float = 80.0, max_gps_accuracy_m: float = 100.0) -> None:
        self.state: PositioningState = PositioningState.INITIALIZING
        self.lat: float | None = None
        self.lon: float | None = None
        self.uncertainty_m: float = 999.0
        self.heading_deg: float = 0.0
        self.source: PositionSource = "gps"
        self.last_ts_ms: int | None = None
        self.last_gps_ts_ms: int | None = None
        self.drift_m: float = 0.0
        self.offline: bool = False
        self.vo_lost_streak: int = 0
        self.max_uncertainty_m = max_uncertainty_m
        self.max_gps_accuracy_m = max_gps_accuracy_m

    def _valid_ts(self, ts_ms: int) -> bool:
        if self.last_ts_ms is not None and ts_ms < self.last_ts_ms:
            return False
        return True

    def set_offline(self, offline: bool) -> None:
        self.offline = offline
        if offline and self.lat is not None and self.state in (PositioningState.HYBRID_TRACKING, PositioningState.GPS_ONLY):
            self.state = PositioningState.OFFLINE_TRACKING

    def begin_visual_localization(self) -> None:
        if self.state in (PositioningState.INITIALIZING, PositioningState.GPS_ONLY, PositioningState.TRACKING_LOST):
            self.state = PositioningState.VISUAL_LOCALIZING

    def on_gps(self, lat: float, lon: float, accuracy_m: float, ts_ms: int) -> bool:
        """Fuse GPS fix; returns False if rejected as noisy/inconsistent."""
        if not self._valid_ts(ts_ms) or accuracy_m < 0 or accuracy_m > self.max_gps_accuracy_m:
            return False
        if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
            return False

        if self.lat is not None and self.lon is not None and self.last_gps_ts_ms is not None:
            dt_s = max((ts_ms - self.last_gps_ts_ms) / 1000.0, 0.1)
            jump_m = haversine_m(self.lat, self.lon, lat, lon)
            if jump_m / dt_s > 15.0 and accuracy_m > 20.0:
                return False

        if self.lat is None or self.lon is None:
            self.lat, self.lon = lat, lon
            self.uncertainty_m = accuracy_m
            self.source = "gps"
            self.state = PositioningState.OFFLINE_TRACKING if self.offline else PositioningState.GPS_ONLY
        else:
            w_curr = 1.0 / max(self.uncertainty_m ** 2, 1.0)
            w_gps = 1.0 / max(accuracy_m ** 2, 1.0)
            k = w_gps / (w_curr + w_gps)
            self.lat = self.lat + k * (lat - self.lat)
            self.lon = self.lon + k * (lon - self.lon)
            self.uncertainty_m = math.sqrt(1.0 / (w_curr + w_gps))
            if self.state == PositioningState.INITIALIZING:
                self.state = PositioningState.GPS_ONLY

        self.last_gps_ts_ms = ts_ms
        self.last_ts_ms = ts_ms
        return True

    def on_server_localization(self, lat: float, lon: float, uncertainty_m: float, ts_ms: int) -> None:
        """Anchor/correct position from server visual localization."""
        if not self._valid_ts(ts_ms):
            return
        self.lat = lat
        self.lon = lon
        self.uncertainty_m = max(uncertainty_m, 1.0)
        self.source = "visual_vicinity"
        self.drift_m = 0.0
        self.vo_lost_streak = 0
        self.state = PositioningState.OFFLINE_TRACKING if self.offline else PositioningState.HYBRID_TRACKING
        self.last_ts_ms = ts_ms

    def on_imu_step(
        self,
        heading_deg: float,
        step_length_m: float,
        accel_mag: float,
        gyro_z_rad_s: float,
        ts_ms: int,
    ) -> bool:
        """Update dead-reckoning with step + complementary heading fusion."""
        if not self._valid_ts(ts_ms) or self.lat is None or self.lon is None:
            return False

        dt_s = 0.0 if self.last_ts_ms is None else min((ts_ms - self.last_ts_ms) / 1000.0, 2.0)
        gyro_delta_deg = math.degrees(gyro_z_rad_s * dt_s)
        predicted_heading = (self.heading_deg + gyro_delta_deg) % 360.0
        # Complementary filter: 90% gyro prediction, 10% magnetometer/compass
        diff = ((heading_deg - predicted_heading + 540.0) % 360.0) - 180.0
        self.heading_deg = (predicted_heading + 0.1 * diff) % 360.0

        stationary = step_length_m <= 0.01 and abs(accel_mag - 9.81) < 0.35
        if not stationary and step_length_m > 0.0:
            rad = math.radians(self.heading_deg)
            north_m = step_length_m * math.cos(rad)
            east_m = step_length_m * math.sin(rad)
            self.lat, self.lon = offset_wgs84(self.lat, self.lon, north_m, east_m)
            step_unc = step_length_m * 0.15
            self.uncertainty_m += step_unc
            self.drift_m += step_unc
            self.source = "dead_reckoning"

        self.last_ts_ms = ts_ms
        if self.uncertainty_m > self.max_uncertainty_m:
            self.state = PositioningState.RELOCALIZING if not self.offline else PositioningState.TRACKING_LOST
        return True

    def on_visual_odometry(self, vo: VOEstimate, ts_ms: int) -> None:
        """Incorporate monocular VO quality and tracking-loss detection (no unscaled metric step)."""
        if not self._valid_ts(ts_ms):
            return
        self.last_ts_ms = ts_ms
        if vo.quality == "lost":
            self.vo_lost_streak += 1
            if self.vo_lost_streak >= 3 and self.state == PositioningState.HYBRID_TRACKING:
                self.state = PositioningState.OFFLINE_TRACKING if self.offline else PositioningState.RELOCALIZING
        else:
            self.vo_lost_streak = 0
            if self.state == PositioningState.RELOCALIZING and vo.quality == "good":
                self.state = PositioningState.OFFLINE_TRACKING if self.offline else PositioningState.HYBRID_TRACKING

    def estimate(self) -> PositionEstimate | None:
        if self.lat is None or self.lon is None or self.last_ts_ms is None:
            return None
        return PositionEstimate(
            lat=self.lat,
            lon=self.lon,
            accuracyMeters=round(self.uncertainty_m, 2),
            source=self.source,
            state=self.state,
            headingDeg=round(self.heading_deg, 2),
            timestampMs=self.last_ts_ms,
            driftMeters=round(self.drift_m, 2),
        )
