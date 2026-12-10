# Security

This is a local exhibition prototype. Do not expose its HTTP service publicly.
Use loopback by default or a trusted private LAN for a consented demonstration.
Administrative endpoints require loopback access or an explicitly configured bearer token.
Do not publish tokens, survey coordinates, faces, reference images without permission, or device logs.
Recognition requests contain camera images and may contain GPS coordinates.
Sharing is explicit, foreground-only and revocable; verify revocation with a second client.

Report issues privately to the repository owner. No public security contact has been configured.
Production TLS, authentication, retention policies and abuse controls remain deployment work.
