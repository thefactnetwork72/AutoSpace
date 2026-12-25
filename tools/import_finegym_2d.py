#!/usr/bin/env python3
"""Convert FineGym-skeleton CC BY 4.0 pickle data into a tiny 2D JSON asset.

Only pose coordinates and labels are exported. No RGB/video, source URLs, or
person identifiers are copied. Run only on the official FineGym-skeleton file.
"""
import argparse
import json
import pickle
from pathlib import Path

import numpy as np


def compact_sequence(annotation, max_frames):
    points = np.asarray(annotation["keypoint"], dtype=np.float32)[0]
    scores = np.asarray(annotation["keypoint_score"], dtype=np.float32)[0]
    if points.ndim != 3 or points.shape[1:] != (17, 2):
        return None
    count = len(points)
    if count < 2:
        return None
    indices = np.linspace(0, count - 1, min(count, max_frames)).round().astype(int)
    points = points[indices]
    scores = scores[indices]
    valid = scores > 0.15
    if not valid.any():
        return None
    valid_points = points[valid]
    low = valid_points.min(axis=0)
    high = valid_points.max(axis=0)
    span = np.maximum(high - low, 1.0)
    normalized = np.clip((points - low) / span, 0.0, 1.0)
    normalized[scores < 0.15] = 0.0
    return {
        "label": int(annotation["label"]),
        "frames": [
            [[round(float(x), 4), round(float(y), 4), round(float(score), 3)]
             for (x, y), score in zip(frame, confidence)]
            for frame, confidence in zip(normalized, scores)
        ],
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("pickle_file", type=Path)
    parser.add_argument("output_json", type=Path)
    parser.add_argument("--max-frames", type=int, default=24)
    parser.add_argument("--samples-per-class", type=int, default=2)
    parser.add_argument("--labels", type=str, default="",
                        help="Optional comma-separated FineGym class IDs")
    args = parser.parse_args()
    if args.max_frames < 2 or args.samples_per_class < 1:
        parser.error("max-frames must be >= 2 and samples-per-class >= 1")
    allowed = {int(x) for x in args.labels.split(",") if x.strip()} or None

    # Pickle must come from the official dataset source; never process user uploads.
    with args.pickle_file.open("rb") as handle:
        dataset = pickle.load(handle)

    counts = {}
    output = []
    for annotation in dataset.get("annotations", []):
        label = int(annotation.get("label", -1))
        if allowed is not None and label not in allowed:
            continue
        if counts.get(label, 0) >= args.samples_per_class:
            continue
        sequence = compact_sequence(annotation, args.max_frames)
        if sequence is None:
            continue
        output.append(sequence)
        counts[label] = counts.get(label, 0) + 1

    payload = {
        "format": "autospace-finegym-2d-v1",
        "license": "CC-BY-4.0",
        "source": "Lozumi/FineGym-skeleton Gym99-skeleton-V2",
        "keypoints": ["nose", "left_eye", "right_eye", "left_ear", "right_ear",
                      "left_shoulder", "right_shoulder", "left_elbow", "right_elbow",
                      "left_wrist", "right_wrist", "left_hip", "right_hip",
                      "left_knee", "right_knee", "left_ankle", "right_ankle"],
        "coordinate_space": "per-sequence normalized 2D x,y plus confidence",
        "sequences": output,
    }
    args.output_json.parent.mkdir(parents=True, exist_ok=True)
    args.output_json.write_text(json.dumps(payload, separators=(",", ":")), encoding="utf-8")
    print(f"Exported {len(output)} sequences from {len(counts)} classes to {args.output_json}")


if __name__ == "__main__":
    main()
