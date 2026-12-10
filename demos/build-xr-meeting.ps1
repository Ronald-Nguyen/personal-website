# Builds the XR-Meeting WebGL player and copies it into demos\xr-meeting\.
# Needs Unity 6000.6.5f1 with "Web Build Support" and an activated licence.
#   powershell -ExecutionPolicy Bypass -File demos\build-xr-meeting.ps1          build and copy
#   powershell -ExecutionPolicy Bypass -File demos\build-xr-meeting.ps1 -Deploy  ... and rebuild the site (goes live)
param(
    [string]$Project = (Join-Path $env:USERPROFILE "xr-meeting\XR-Meetingroom"),
    [string]$Unity = "C:\Program Files\Unity\Hub\Editor\6000.6.5f1\Editor\Unity.exe",
    [switch]$Deploy
)
$ErrorActionPreference = "Stop"

if (-not (Test-Path $Unity)) { throw "Unity not found: $Unity" }
if (-not (Test-Path (Join-Path (Split-Path $Unity) "Data\PlaybackEngines\WebGLSupport"))) {
    throw "The module 'Web Build Support' is missing for this Unity version."
}

$output = Join-Path $Project "Builds\WebGL"
$log = Join-Path $Project "Logs\webgl-build.log"
New-Item -ItemType Directory -Force (Split-Path $log) | Out-Null
# Remove the previous output, so a failed build cannot pass as a new one.
if (Test-Path $output) { Remove-Item -Recurse -Force $output }

Write-Host "Building (10-30 minutes, longer the first time). Log: $log"
$unityArgs = "-batchmode -quit -projectPath `"$Project`" -buildTarget WebGL " +
             "-executeMethod WebGLBuild.BuildFromCommandLine -webglRelease -logFile `"$log`""
$p = Start-Process $Unity -ArgumentList $unityArgs -PassThru
$null = $p.Handle   # keeps ExitCode readable after the process has ended
$p.WaitForExit()
if ($p.ExitCode -ne 0 -or -not (Test-Path (Join-Path $output "index.html"))) {
    throw "Unity build failed (exit code $($p.ExitCode)). See $log"
}

$target = Join-Path $PSScriptRoot "xr-meeting"
if (Test-Path $target) { Remove-Item -Recurse -Force $target }
Copy-Item -Recurse $output $target
Write-Host "Copied to $target"
& (Join-Path $PSScriptRoot "hash-xr-meeting.ps1") -Folder $target

if ($Deploy) { & (Join-Path $PSScriptRoot "..\site.ps1") up }
