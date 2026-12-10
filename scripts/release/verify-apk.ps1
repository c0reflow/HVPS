param([Parameter(Mandatory=$true)][string]$Apk,[string]$SdkRoot=$env:ANDROID_HOME)
$ErrorActionPreference='Stop'
$file=(Resolve-Path -LiteralPath $Apk).Path
$tools=Join-Path $SdkRoot 'build-tools/36.0.0'
& "$tools/apksigner.bat" verify --verbose --print-certs $file
if($LASTEXITCODE){throw 'APK signature invalid'}
& "$tools/aapt.exe" dump badging $file
if($LASTEXITCODE){throw 'APK manifest unreadable'}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip=[IO.Compression.ZipFile]::OpenRead($file)
try {
    foreach($entry in $zip.Entries){
        $stream=$entry.Open()
        try{$stream.CopyTo([IO.Stream]::Null)}finally{$stream.Dispose()}
    }
    if(!$zip.GetEntry('AndroidManifest.xml') -or !$zip.GetEntry('classes.dex')){throw 'Missing APK entries'}
}finally{$zip.Dispose()}
Get-FileHash -Algorithm SHA256 -LiteralPath $file
