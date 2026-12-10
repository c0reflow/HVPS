# Known limitations

- No physical-device acceptance or surveyed horizontal-error evaluation has been performed in this session.
- Relative camera flow has unknown metric scale. Steps use an assumed stride and drift. No full VIO/EKF or exact camera pose.
- CameraX, MapLibre Native and OpenCV Android remain unavailable in the restricted dependency environment. Fallback build works without them.
- Offline streets and local graph routing are implemented. Offline geographic visual recognition, nationwide maps and offline raster basemaps are not.
- Current saved-region UI uses bounded rectangle/radius selection. Ellipse/freehand regions, manual waypoint editing, alternative walking routes and true 3D buildings remain incomplete.
- Sensor diagnostics report availability and freshness. Full bias calibration and fusion consistency validation are not implemented.
- Online place search needs network and a permitted service. Local route connectivity depends on OSM data; otherwise the app displays direct bearing.
- Debug signing is for demonstration. Production signing and model/image redistribution terms require owner action.
- Historical source history contains local environment paths. Do not push existing history publicly before the owner reviews those disclosures. No history rewrite was performed.
- Held-out recognition cases (unseen viewpoints, obstructions, recent/historical changes and logo-only queries) need an authorized dataset and independent human acceptance.
