# Third-party 2D motion and interaction data

## KIT Bimanual Actions Dataset — CC0 annotations and derived data

Source: https://bimanual-actions.humanoids.kit.edu/original_dataset  
Terms: https://bimanual-actions.humanoids.kit.edu/terms-of-use

AutoSpace uses the dataset's CC0-licensed annotations/derived-data taxonomy as a reference for compact 2D interaction profiles:
- Per-hand temporal action labels: approach, retreat, lift, place, hold, pour, cut, hammer, saw, stir, screw, drink, wipe.
- 2D body-pose, 2D hand-pose and 2D object-box formats inform the 2D contact-point representation.
- The dataset's documented object and spatial-relation labels inform object selection and contact-state semantics.

The RGB/depth recordings are scientific-use-only and are not included. AutoSpace does not include raw pose archives, 3D boxes, 3D assets, 3D skeletons or 3D animation clips. Runtime curves and drawing code are AutoSpace's own 2D implementation.

Dataset reference: Dreher, C. R. G., Wächter, M. and Asfour, T. (2020), "Learning Object-Action Relations from Bimanual Human Demonstration Using Graph Networks", IEEE RA-L 5(1), 187–194, DOI: 10.1109/LRA.2019.2949221.

## Online hybrid motion library

The Android renderer refreshes a small versioned catalog from:
`https://raw.githubusercontent.com/thefactnetwork72/AutoSpace/main/motion-library/v1/index.json`

- The online catalog currently contains compact KIT-derived 2D action/contact profiles only (13 actions); it is not raw pose footage or a FineGym keypoint sequence export.
- `RemoteMotionLibrary` validates the schema and numeric ranges, limits response size, and caches the catalog in app-private storage.
- `RenderWorker` refreshes the catalog before rendering. `ProceduralMotionEngine` uses online values when present, then falls back to local CC0-derived profiles if the network is unavailable.
- The catalog can be updated independently of an APK release. Frame generation remains local and deterministic; no per-frame network requests are made.
- The catalog is hosted in this repository; no third-party service key is required.

FineGym's actual 2D keypoint sequences are **not yet published in this catalog or played by the Android rig**. They require a separate validated pose-to-rig adapter and must retain the CC BY 4.0 attribution below.

## FineGym-skeleton V2 — CC BY 4.0 2D keypoints

Source: https://huggingface.co/datasets/Lozumi/FineGym-skeleton  
Dataset card: https://huggingface.co/datasets/Lozumi/FineGym-skeleton/blob/main/README.md  
License: https://creativecommons.org/licenses/by/4.0/

The publisher's dataset card explicitly licenses the extracted skeleton annotations under CC BY 4.0 and states that the distributed files contain pose annotations, not the underlying RGB videos. Gym99 V2 contains 34,803 annotated instances and Gym288 V2 contains 38,935. Each instance has 17 COCO-style 2D keypoints per frame with confidence scores. Only these extracted 2D keypoints may be considered for import; the separate FineGym RGB videos remain the property of their original sources and are excluded.

### Import pipeline

`tools/import_finegym_2d.py` converts the official Gym99-skeleton-V2 pickle into a compact JSON asset:
- Downsamples each selected sequence to at most 24 frames by default.
- Normalizes 17 2D joints to a per-sequence 0..1 coordinate space and preserves confidence.
- Limits the number of sequences per class; optional `--labels` selects class IDs.
- Exports only class IDs and pose coordinates. It does not export RGB frames, video, source clip IDs, or identifying metadata.
- The pickle is a trusted-source input and must be downloaded from the official dataset page; do not process arbitrary uploaded pickle files.

Example:
```bash
python tools/import_finegym_2d.py Gym99-skeleton-V2.pkl app/src/main/assets/finegym_2d.json --samples-per-class 2 --max-frames 24
```

The importer is now in the repository. The resulting compact JSON is **not yet bundled or consumed by the Android renderer**; that next integration step requires extracting and validating a selected pose subset, then mapping its joints onto AutoSpace's 2D character rig. No claim is made that FineGym animation playback is active yet.

Required attribution when redistributing derived sequences:
"FineGym-skeleton V2, Lozumi, licensed under CC BY 4.0." Include the dataset URL and license URL with the bundled asset. Also cite:
- Shao et al. (2020), "FineGym: A Hierarchical Video Dataset for Fine-grained Action Understanding", CVPR, pp. 2616–2625.
- Shao, Shi and Liu, "FineTec: Fine-Grained Action Recognition Under Temporal Corruption via Skeleton Decomposition and Sequence Completion", AAAI 2026, DOI: 10.1609/aaai.v40i11.37838.

## Dataset selection rules

Only use 2D datasets whose exact asset/annotation license permits redistribution and the intended use. Prefer CC0, CC BY 4.0, MIT or Apache-2.0. Keep non-commercial/research-only data out of the app and repository. Do not include RGB/video or 3D data.
