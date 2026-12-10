# Local model installation

Models execute on the host backend, not inside the APK.
Install reviewed upstream sources into `backend/vision/vendor/accelerated_features` and `backend/vision/vendor/MixVPR`.
XFeat requires `weights/xfeat.pt` from the corresponding upstream distribution.
MixVPR requires `checkpoints/resnet50_MixVPR_4096_channels(1024)_rows(4).ckpt`.
The inspected MixVPR checkpoint SHA-256 was `97528606773e9920e93ca4d211daeabf1c7312480f38b45379ee5551a1b4dd24`.
Use official verlab/accelerated_features and amaralibey/MixVPR releases; review licenses before installing or redistributing. Runtime XFeat downloads are disabled.

The repository deliberately does not bundle vendor code or checkpoints. A missing learned model must degrade to the available classical algorithms, with availability reported by the persistent worker. `algorithmsExecuted` is a separate per-request list.

After setup run `node checks/production-pilot.mjs` from the repository root. It performs real HTTP requests and requires actual MixVPR execution. Synthetic fixtures test engineering behavior, not geographic accuracy. Cold initialization can exceed 20 seconds; warm the service before demonstration.
