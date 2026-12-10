# Dependency recovery investigation

The verified 131aa7d APK and its caches were retained. The fallback compiler script remains usable. No system-wide DNS, proxy, firewall or routing setting was changed.

| Possible cause | Observed evidence | Conclusion |
|---|---|---|
| Host DNS configuration | Resolve-DnsName returned Access is denied. Reading configured DNS servers through CIM was also denied. | The execution environment cannot inspect host DNS. A broken host DNS configuration has not been established. |
| Network restrictions | curl could not resolve repo.maven.apache.org or dl.google.com. The browser attachment fallback timed out. | Dependency download is currently blocked in the available execution environment. |
| Gradle offline mode | Earlier verification commands explicitly used --offline. Project gradle.properties has no offline setting and no user Gradle properties file exists. | Offline invocations prevent downloads, but removing that flag cannot resolve denied DNS access. |
| Repository configuration | Plugin management and dependency resolution declare Google Maven and Maven Central. Plugin IDs map to their normal Maven modules. | Repository configuration is appropriate. |
| Missing cached artifacts | Standard compilation reports missing kotlin-stdlib 2.2.21 and annotations 13.0 artifacts. CameraX, MapLibre Native and OpenCV Android artifacts were not present in the inspected cache. | The normal native dependency path cannot build from the currently available cache. |

## Recovery performed

The isolated build-offline.ps1 script compiles the current source with the Kotlin compiler/runtime shipped in the installed Gradle 8.13 distribution and packages it through the existing Android Gradle plugin and SDK AAPT2 binary. This does not install packages or remove caches.

Native CameraX, MapLibre Native and OpenCV remain blocked by artifact availability. The APK retains its platform camera, native OSM street renderer and optional MapLibre GL JS map. On-device relative flow remains independent of geographic positioning.

## Safe recovery once artifact access is available

Run the normal Gradle wrapper without --offline from frontend + app, using the existing JDK 17 and Android SDK. First verify repository DNS and HTTPS access from the same execution context. Restore the pinned Kotlin runtime/compiler artifacts before introducing native dependencies. Keep the existing APK and fallback script during dependency verification.

System DNS/network changes require owner approval and were not attempted. A network-enabled execution context or restored dependency artifacts are required to advance the native libraries.
