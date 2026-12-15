"""Local-only playback classification. Never produces strategy evidence."""
import math
from dataclasses import dataclass

TARGET_SECONDS = 180
STALL_SECONDS = 1.0


@dataclass(frozen=True)
class Observation:
    started_4k: bool
    media_seconds: float
    wall_seconds: float
    stalls: int = 0
    lower_resolution: bool = False
    valid: bool = True


def classify(observation: Observation) -> tuple[str, str]:
    if (not observation.valid or not observation.started_4k
            or not all(math.isfinite(x) and x >= 0
                       for x in (observation.media_seconds, observation.wall_seconds))
            or observation.stalls < 0):
        return ("UNKNOWN", "UNKNOWN")
    if observation.stalls:
        return ("PASS", "STALLED")
    if observation.lower_resolution:
        return ("PASS", "QUALITY_DROPPED")
    if min(observation.media_seconds, observation.wall_seconds) >= TARGET_SECONDS:
        return ("PASS", "PASS")
    return ("PASS", "UNKNOWN")
