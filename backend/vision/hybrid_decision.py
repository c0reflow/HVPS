"""Hybrid localization decision engine with explicit competition states."""

from __future__ import annotations

from enum import Enum
from typing import Any


class DecisionState(str, Enum):
    MATCHED = "MATCHED"
    UNCERTAIN = "UNCERTAIN"
    NO_MATCH = "NO_MATCH"
    GPS_CONFLICT = "GPS_CONFLICT"
    INSUFFICIENT_REFERENCE_DATA = "INSUFFICIENT_REFERENCE_DATA"


def decide_localization(
    candidate_count: int,
    sift_result: dict[str, Any],
    xfeat_result: dict[str, Any] | None = None,
    gps_conflict: bool = False,
) -> dict[str, Any]:
    """Combine classical, learned, and GPS evidence into an explicit decision state."""
    if candidate_count == 0:
        return {"decisionState": DecisionState.INSUFFICIENT_REFERENCE_DATA.value, "status": "no_match"}

    if gps_conflict:
        return {"decisionState": DecisionState.GPS_CONFLICT.value, "status": "no_match"}

    if sift_result.get("status") == "ok":
        return {"decisionState": DecisionState.MATCHED.value, **sift_result}

    if xfeat_result and xfeat_result.get("valid"):
        return {
            "decisionState": DecisionState.UNCERTAIN.value,
            "status": "no_match",
            "xfeatFallback": xfeat_result,
        }

    return {"decisionState": DecisionState.NO_MATCH.value, **sift_result}
