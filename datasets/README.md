# Dataset initialization

Keep private surveys outside tracked source, selected with `HVPS_DATASET_DIR`.
See `backend/data/fixtures/manifest.json` for the manifest shape and `backend/vision/importer.py` for validation.
Use your own authorized images and measured landmark coordinates with explicit uncertainty.
The landmark position describes a vicinity; it is not a precise camera observation pose.
Multiple referenceImages belong to one canonical landmark ID. Keep held-out query images separate.

Run `python backend/vision/generate_fixtures.py` only for synthetic tests. Never use fixtures as the live survey dataset. The pilot entry point rejects that directory.
Survey initialization without references should return INSUFFICIENT_REFERENCE_DATA, not invented matches.
