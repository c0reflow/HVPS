param(
    [string]$GradleHome,
    [string]$SdkRoot = $env:ANDROID_HOME
)
$ErrorActionPreference = 'Stop'
$project = Join-Path $PSScriptRoot 'frontend + app'
if (!$GradleHome) {
    $launcher = Get-ChildItem "$env:USERPROFILE\.gradle\wrapper\dists\gradle-8.13-bin" -Filter gradle.bat -Recurse | Select-Object -First 1
    if (!$launcher) { throw 'Cached Gradle 8.13 is required' }
    $GradleHome = Split-Path (Split-Path $launcher.FullName)
}
$lib = Join-Path $GradleHome 'lib'
$androidJar = Join-Path $SdkRoot 'platforms\android-35\android.jar'
$stdlib = Join-Path $lib 'kotlin-stdlib-2.0.21.jar'
$annotations = Join-Path $lib 'annotations-24.0.1.jar'
foreach ($required in @($androidJar, $stdlib, $annotations, "$lib\kotlin-compiler-embeddable-2.0.21.jar")) {
    if (!(Test-Path -LiteralPath $required)) { throw "Required cached artifact missing: $required" }
}
$build = Join-Path $project 'build'
$javaOutput = Join-Path $build 'offline-java'
$kotlinOutput = Join-Path $project 'app\build\tmp\kotlin-classes\debug'
New-Item -ItemType Directory -Force $javaOutput, $kotlinOutput | Out-Null
# Remove stale compiler products after Java/Kotlin source moves. APKs and caches remain intact.
foreach ($output in @($javaOutput, $kotlinOutput)) {
    $resolvedOutput = (Resolve-Path -LiteralPath $output).Path
    $resolvedProject = (Resolve-Path -LiteralPath $project).Path
    if (!$resolvedOutput.StartsWith($resolvedProject + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Compiler output escaped the Android project'
    }
    Get-ChildItem -LiteralPath $resolvedOutput -Recurse -File |
        Where-Object { $_.Extension -in '.class', '.kotlin_module' } |
        ForEach-Object { Remove-Item -LiteralPath $_.FullName }
}
$sourceRoot = Join-Path $project 'app\src\main\java'
$javaSources = @(Get-ChildItem $sourceRoot -Filter '*.java' -Recurse | ForEach-Object FullName)
& "$env:JAVA_HOME\bin\javac.exe" --release 8 -d $javaOutput @javaSources
if ($LASTEXITCODE) { throw 'Java compilation failed' }
$compilerJars = @(
    "$lib\kotlin-compiler-embeddable-2.0.21.jar",
    $stdlib, "$lib\kotlin-script-runtime-2.0.21.jar",
    "$lib\kotlin-reflect-2.0.21.jar", "$lib\kotlin-daemon-embeddable-2.0.21.jar",
    "$lib\trove4j-1.0.20200330.jar", "$lib\kotlinx-coroutines-core-jvm-1.6.4.jar", $annotations
)
$kotlinSources = @(Get-ChildItem $sourceRoot -Filter '*.kt' -Recurse | ForEach-Object FullName)
$classpath = @($androidJar, $stdlib, $annotations, $javaOutput) -join [IO.Path]::PathSeparator
& "$env:JAVA_HOME\bin\java.exe" -Xmx768m -cp ($compilerJars -join [IO.Path]::PathSeparator) org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -classpath $classpath -d $kotlinOutput @kotlinSources
if ($LASTEXITCODE) { throw 'Kotlin compilation failed' }
# The normal project continues to use its pinned Kotlin plugin. This invocation supplies
# already-compiled classes and the matching local runtime to the existing Android packager.
$init = Join-Path $build 'offline-init.gradle'
$runtimePath = $stdlib.Replace('\','/').Replace("'","\\'")
$script = @"
allprojects {
    afterEvaluate { p ->
        if (p.path == ':app') {
            p.dependencies.add('implementation', p.files('$runtimePath'))
            p.tasks.configureEach { if (name == 'compileDebugKotlin') enabled = false }
        }
    }
}
"@
[IO.File]::WriteAllText($init, $script)
$env:GRADLE_USER_HOME = Join-Path $PSScriptRoot '..\work\gradle'
$env:GRADLE_RO_DEP_CACHE = Join-Path $env:USERPROFILE '.gradle\caches'
$env:ANDROID_USER_HOME = Join-Path $PSScriptRoot '..\work\android-user'
& "$GradleHome\bin\gradle.bat" -p $project --offline --no-daemon -I $init "-Pkotlin.stdlib.default.dependency=false" "-Pandroid.aapt2FromMavenOverride=$SdkRoot\build-tools\36.0.0\aapt2.exe" :app:assembleDebug
if ($LASTEXITCODE) { throw 'Android packaging failed' }
