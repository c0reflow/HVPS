param(
    [string]$LanAddress = '127.0.0.1',
    [ValidateRange(1,65535)][int]$Port = 8080,
    [string]$DatasetDir
)
$ErrorActionPreference='Stop'
$parts=$LanAddress.Split('.')
if($parts.Count -ne 4){throw 'Use the computer private LAN IPv4 address'}
$numbers=@($parts|ForEach-Object{[int]$_})
if(@($numbers|Where-Object{$_ -lt 0 -or $_ -gt 255}).Count){throw 'Invalid IPv4 address'}
$private=$numbers[0] -eq 127 -or $numbers[0] -eq 10 -or
    ($numbers[0] -eq 192 -and $numbers[1] -eq 168) -or
    ($numbers[0] -eq 172 -and $numbers[1] -ge 16 -and $numbers[1] -le 31)
if(!$private){throw 'Prototype service requires a loopback or private LAN address'}
$python=$env:HVPS_PYTHON_BIN
if(!$python){$python=Join-Path $PSScriptRoot 'backend/.venv/Scripts/python.exe'}
if(!(Test-Path -LiteralPath $python)){throw 'Set HVPS_PYTHON_BIN to the existing OpenCV Python executable'}
& $python -c "import cv2,numpy"
if($LASTEXITCODE){throw 'Python environment needs opencv-python-headless and numpy'}
if(!$DatasetDir){
    $existing=Join-Path $PSScriptRoot '../hvps-antigravity/backend/data/survey'
    $DatasetDir=if(Test-Path -LiteralPath $existing){[IO.Path]::GetFullPath($existing)}else{Join-Path $PSScriptRoot 'backend/data/survey'}
}
$env:HVPS_PYTHON_BIN=$python
$env:HVPS_DATASET_DIR=[IO.Path]::GetFullPath($DatasetDir)
$env:HOST=$LanAddress
$env:PORT=$Port.ToString()
$env:HVPS_PUBLIC_ORIGIN="http://${LanAddress}:$Port"
$env:OMP_NUM_THREADS='2'
$env:MKL_NUM_THREADS='2'
Write-Host "Phone backend address: $env:HVPS_PUBLIC_ORIGIN"
Write-Host 'Allow approximately 45 seconds for CPU model warmup before the first scan.'
& node (Join-Path $PSScriptRoot 'run-pilot.mjs')
exit $LASTEXITCODE
