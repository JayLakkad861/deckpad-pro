# Builds and signs a release into dist. Asks for the passwords of both keys (see make-keys.ps1); they are not stored.
# First raise the version and build the Android app:  cd android; .\gradlew assembleRelease
#   powershell -ExecutionPolicy Bypass -File tools\release.ps1 -Notes "What changed"
param(
    [string]$Notes = "",
    [string]$Keys = "$HOME\DeckPad-keys",
    [string]$Python = "python",
    [string]$Java = $env:JAVA_HOME,
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk",
    [string]$Iscc = ""
)
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$dist = Join-Path $root "dist"
function Stop-Release($text) { Write-Host "`n$text" -ForegroundColor Red; exit 1 }

$version = [regex]::Match((Get-Content "$root\pc\deckpad\__init__.py" -Raw), '\d+\.\d+\.\d+').Value
$built = "$root\android\app\build\outputs\apk\release\app-release.apk"
if (-not (Test-Path $built)) { Stop-Release "Build the Android app first: cd android; .\gradlew assembleRelease" }
$signer = Get-ChildItem "$Sdk\build-tools\*\lib\apksigner.jar" -ErrorAction SilentlyContinue | Select-Object -Last 1
$javaExe = "$Java\bin\java.exe"
if (-not $signer -or -not (Test-Path $javaExe)) { Stop-Release "Java or the Android SDK was not found. Pass -Java and -Sdk." }
New-Item -ItemType Directory -Force $dist | Out-Null

Write-Host "DeckPad Pro $version`nNothing shows on the screen while you type a password." -ForegroundColor Cyan
$apk = Join-Path $dist "DeckPadPro-$version.apk"
Remove-Item "$dist\*.apk" -ErrorAction SilentlyContinue
foreach ($try in 1..3) {
    Write-Host "`n1 of 3: password of the ANDROID key" -ForegroundColor Yellow
    & $javaExe -jar $signer.FullName sign --ks "$Keys\deckpad-android.jks" --ks-key-alias deckpad --v4-signing-enabled false --out $apk $built
    if ($LASTEXITCODE -eq 0) { break }
    Remove-Item $apk -ErrorAction SilentlyContinue
}
if (-not (Test-Path $apk)) { Stop-Release "The Android app was not signed." }

Write-Host "`n2 of 3: building the Windows app. This takes about a minute..." -ForegroundColor Yellow
$options = @(); if ($Iscc) { $options = "--iscc", $Iscc }
& $Python "$root\pc\packaging\build.py" @options
$setup = Join-Path $dist "DeckPadPro-$version-Setup.exe"
if ($LASTEXITCODE -ne 0 -or -not (Test-Path $setup)) { Stop-Release "The Windows app was not built." }

foreach ($try in 1..3) {
    Write-Host "`n3 of 3: password of the UPDATE key" -ForegroundColor Yellow
    & $Python "$root\pc\tools\release.py" sign --key "$Keys\deckpad-update.key" --setup $setup --notes $Notes
    if ($LASTEXITCODE -eq 0) {
        Write-Host "`nDone. Everything for the release is in $dist" -ForegroundColor Green
        exit 0
    }
}
Stop-Release "The update was not signed."
