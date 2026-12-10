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

## Exact manual commands

Run these in a normal PowerShell terminal on this computer with Internet access. The managed executor currently denies DNS access and its permission profile does not allow a network elevation request. These commands use the existing JDK, SDK and Gradle wrapper. They add downloaded artifacts to the normal Gradle cache without removing any existing artifact or changing system networking.

```powershell
Set-Location 'C:\Users\m0ini\Documents\Codex\2026-12-10\hvps-phase-0-rapid-environment-initialization-3\hvps-codex'
$env:JAVA_HOME='C:\Program Files\Microsoft\jdk-17.0.20.101-hotspot'
$env:ANDROID_HOME='C:\Android\Sdk'
Resolve-DnsName repo.maven.apache.org
Resolve-DnsName dl.google.com
Invoke-WebRequest 'https://repo.maven.apache.org/maven2/' -Method Head
& '.\frontend + app\gradlew.bat' -p '.\dependency-recovery' --no-daemon resolveRecovery
if ($LASTEXITCODE) { throw 'Dependency recovery failed. Preserve the output for diagnosis.' }
& '.\frontend + app\gradlew.bat' -p '.\frontend + app' --no-daemon '-Pandroid.aapt2FromMavenOverride=C:\Android\Sdk\build-tools\36.0.0\aapt2.exe' :app:assembleDebug
```

If Gradle reports ambiguous native variants or an unavailable artifact, preserve that error for targeted correction. The resolver configuration passed an offline `tasks --all` check in 34 seconds. Artifact resolution has not been executed successfully in the restricted environment. The resolver stages native dependencies for subsequent integration. The Android application continues to use its tested fallback until native libraries can be compiled and tested.

Do not add `--offline` to the recovery invocation. If this unrestricted terminal also cannot resolve the repositories, investigate host DNS with the owner before changing DNS, VPN, proxy or firewall settings. The existing `build-offline.ps1` and both previous APK files remain available.
