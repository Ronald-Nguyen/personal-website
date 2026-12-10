# Puts a content hash into the Unity build file names (WebGL.data -> WebGL.<hash>.data)
# and updates index.html. nginx and Cloudflare cache these names for a year, so
# every changed file needs a new name. Safe to run twice.
param([string]$Folder = (Join-Path $PSScriptRoot "xr-meeting"))
$ErrorActionPreference = "Stop"

$index = Join-Path $Folder "index.html"
$html = [IO.File]::ReadAllText($index)

foreach ($ext in "loader.js", "data", "framework.js", "wasm") {
    $name = "WebGL.$ext"
    $file = Join-Path $Folder "Build\$name"
    if (-not (Test-Path $file)) { continue }   # already renamed
    if (-not $html.Contains("/$name`"")) { throw "index.html does not reference $name" }
    $hash = (Get-FileHash $file -Algorithm SHA256).Hash.Substring(0, 12).ToLower()
    $hashed = "WebGL.$hash.$ext"
    Rename-Item $file $hashed
    $html = $html.Replace("/$name`"", "/$hashed`"")
    # Written after every rename, so an aborted run leaves a working folder.
    [IO.File]::WriteAllText($index, $html)
    Write-Host "$name -> $hashed"
}
