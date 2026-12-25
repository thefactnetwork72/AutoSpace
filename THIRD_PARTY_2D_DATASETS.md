# Third-party 2D motion and interaction data

## KIT Bimanual Actions Dataset — CC0 annotations and derived data

Source: https://bimanual-actions.humanoids.kit.edu/original_dataset
Terms: https://bimanual-actions.humanoids.kit.edu/terms-of-use

AutoSpace uses the dataset's CC0-licensed annotations/derived-data taxonomy as a reference for its compact 2D interaction profiles:
- Per-hand temporal action labels: approach, retreat, lift, place, hold, pour, cut, hammer, saw, stir, screw, drink, wipe.
- 2D body-pose, 2D hand-pose and 2D object-box formats inform the 2D contact-point representation.
- The dataset's documented object and spatial-relation labels inform object selection and contact-state semantics.

Important scope and license boundary:
- The RGB/depth recordings are scientific-use-only; they are NOT included or redistributed by AutoSpace.
- AutoSpace does NOT include the dataset's large raw pose archives or any 3D boxes/spatial data.
- Only the CC0 annotations/derived-data terms are used as a source for the compact action taxonomy. The runtime animation curves and drawing code are AutoSpace's own 2D implementation, not copied source recordings.
- No 3D assets, 3D skeletons or 3D animation clips from this dataset are used.

Dataset reference:
Dreher, C. R. G., Wächter, M. and Asfour, T. (2020), "Learning Object-Action Relations from Bimanual Human Demonstration Using Graph Networks", IEEE RA-L 5(1), 187–194, DOI: 10.1109/LRA.2019.2949221.

## Adding more datasets

Only add data when its exact asset/annotation license permits redistribution and the intended use. Prefer CC0, CC BY 4.0, MIT or Apache-2.0. Keep non-commercial/research-only data out of the app and repository. This app's animation renderer remains 2D Canvas; any accepted source must be 2D keypoints, 2D boxes, 2D frame sequences, or action annotations that can be converted into 2D profiles.

## FineGym-skeleton — reviewed, not yet bundled

Source: https://huggingface.co/datasets/Lozumi/FineGym-skeleton
Dataset card: CC BY 4.0; Gym99-skeleton-V2 and Gym288-skeleton-V2 provide 17 COCO-style 2D keypoints per frame across 99 and 288 gymnastics action classes. The card describes keypoints as extracted from FineGym RGB subaction clips and says the RGB videos remain the property of their original sources.

Current decision (2026-12-25): **not imported into AutoSpace yet**. Before redistributing even a compact subset of extracted pose sequences, verify that the dataset publisher has the rights to license those derived keypoints for commercial redistribution independently of the original FineGym source-video terms. The public card states CC BY 4.0, but the underlying-source rights boundary needs a clear provenance check. Do not download or bundle the RGB clips. Do not describe FineGym motion sequences as integrated until a verified, license-compliant subset is actually extracted, attributed, and tested in the renderer.

If cleared, use only a compact subset of 2D keypoint trajectories, normalize coordinates to a 2D character rig, retain the required attribution and source citation, and keep the raw pickle archives out of the APK.
