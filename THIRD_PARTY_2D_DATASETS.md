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
