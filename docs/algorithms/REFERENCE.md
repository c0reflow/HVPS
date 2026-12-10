# Algorithm reference

The executable source is authoritative. Historical architecture timings are targets, not measurements.

| Stage | Implementation | Interpretation |
|---|---|---|
| GPS retrieval | matcher.py compute_search_radius/filter_candidates | Automatic expansion or fixed manual radius; not measured accuracy. |
| Classical matching | SIFT descriptors, BF L2 and ratio filtering | Local image correspondence evidence. |
| Learned matching | xfeat_matcher.py | Optional XFeat; missing assets degrade explicitly. |
| Place retrieval | mixvpr_retriever.py | Optional global embedding similarity, not verified pose or calibrated probability. |
| Geometry | geometric_verification.py | RANSAC homography, convexity, reprojection and spatial coverage; planar image consistency. |
| Ranking | matcher.py | Multi-reference aggregation, GPS contribution and distinct-landmark ambiguity. Weak suggestions stay estimated. |
| Relative flow | Android RelativeTracker.java | Shi-Tomasi points, pyramidal Lucas-Kanade, keyframes/loss; pixel motion has no observable metric scale. |
| Heading and steps | Android MainActivity.kt | Platform orientation and hardware step events; assumed stride, no validated full fusion. |
| Walking route | WalkingMap.java / Guidance.java | Local permitted pedestrian graph, route progress and bearing. Missing connectivity yields explicit direct bearing. |

The production worker preserves loaded models across requests. algorithmsExecuted lists actual selected execution; modelAvailability describes installed running models. Neither implies a correct field result. Landmark coordinates remain separate from navigation GPS.

Evaluation must include unrelated and logo-only queries, independent held-out viewpoints, changing appearance, obstruction, GPS conflict and missing assets. Current synthetic regressions cannot replace these measurements.
