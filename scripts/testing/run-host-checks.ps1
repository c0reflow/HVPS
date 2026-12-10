$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
Push-Location $root
try {
    $env:OMP_NUM_THREADS='2';$env:MKL_NUM_THREADS='2'
    node --test checks/worker-safety.mjs
    if($LASTEXITCODE){throw 'Worker regression failed'}
    node --test --test-concurrency=1 backend/api/server.test.mjs checks/hybrid-decisions.mjs checks/android-fixture-server.test.mjs
    if($LASTEXITCODE){throw 'API regression failed'}
    & backend/.venv/Scripts/python.exe -m unittest discover -s backend/vision -p test_release_contract.py -v
    if($LASTEXITCODE){throw 'Retrieval regression failed'}
    $out=Join-Path $root 'android/build/host-checks'
    New-Item -ItemType Directory -Force $out | Out-Null
    $sources=@(Get-ChildItem android/app/src/main/java/bd/hvps/app -Filter '*.java' | ForEach-Object FullName)
    $checks=@('AndroidNavigationChecks','RegionArchiveChecks','WalkingMapChecks','OsmReaderChecks','RelativeTrackerChecks')
    $tests=@($checks|ForEach-Object{Join-Path $root "android/checks/$_.java"})
    & "$env:JAVA_HOME/bin/javac.exe" -d $out @sources @tests
    if($LASTEXITCODE){throw 'Host Java compile failed'}
    foreach($check in $checks){
        & "$env:JAVA_HOME/bin/java.exe" -cp $out $check
        if($LASTEXITCODE){throw "$check failed"}
    }
} finally {Pop-Location}
