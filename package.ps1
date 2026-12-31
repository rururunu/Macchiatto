param([switch]$Msi, [string]$Output, [string]$Jbr = $env:JBR_HOME)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $version = [regex]::Match((Get-Content 'build.gradle' -Raw), "version = '([0-9.]+)'").Groups[1].Value
    if (!$version -or !(Select-String -Quiet -SimpleMatch -Path 'src/main/kotlin/app/macchiatto/Releases.kt' -Pattern ('appVersion = "' + $version + '"'))) { throw 'Check application version' }
    if (!$Output) { $Output = "dist/compose-$version" }
    if (!$env:JAVA_HOME) { throw 'Set JAVA_HOME to JDK 25 or later' }
    $env:Path = "$env:JAVA_HOME\bin;$env:Path"
    if (!$Jbr -or !(Test-Path -LiteralPath "$Jbr\bin\server\jvm.dll") -or
        !(Select-String -Quiet -LiteralPath "$Jbr\release" -Pattern 'JBR-25')) { throw 'Set JBR_HOME to JetBrains Runtime 25' }
    & .\gradlew.bat --console=plain test jar resolveDesktop
    if ($LASTEXITCODE) { throw 'Gradle build failed' }
    $stage = Join-Path "build" ("bundle-" + [guid]::NewGuid().ToString("N"))
    New-Item -ItemType Directory -Path $stage -Force | Out-Null
    Copy-Item -LiteralPath "build/libs/Macchiatto-$version.jar" -Destination $stage
    Get-ChildItem -LiteralPath 'build/runtime' -Filter '*.jar' | Copy-Item -Destination $stage
    & java --enable-native-access=ALL-UNNAMED -cp "$stage\*" app.macchiatto.Brand build/icon.ico
    if ($LASTEXITCODE) { throw 'Cannot create application icon' }
    if (Test-Path -LiteralPath "$Output\Macchiatto") { throw "Output already exists. Set -Output to another directory." }
    & jpackage --type app-image --name Macchiatto --app-version $version --vendor Macchiatto --dest $Output --input $stage --icon build/icon.ico `
        --main-jar "Macchiatto-$version.jar" --main-class app.macchiatto.MainKt --runtime-image $Jbr `
        --java-options '--enable-native-access=ALL-UNNAMED'
    if ($LASTEXITCODE) { throw 'jpackage failed' }
    if ($Msi) {
        & jpackage --type msi --name Macchiatto --app-image "$Output\Macchiatto" --dest $Output --app-version $version --vendor Macchiatto --win-menu --win-shortcut --win-per-user-install
        if ($LASTEXITCODE) { throw 'MSI build failed. Check WiX on PATH.' }
    }
    # The marker is only in the portable distribution, never in the MSI.
    New-Item -ItemType File -Path "$Output\Macchiatto\app\portable" | Out-Null
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $base = (Resolve-Path -LiteralPath $Output).Path
    $zip = Join-Path $base "Macchiatto-$version-windows-x64.zip"
    [IO.Compression.ZipFile]::CreateFromDirectory((Join-Path $base 'Macchiatto'), $zip)
    $packages = @($zip)
    if ($Msi) { $packages += Join-Path $base "Macchiatto-$version.msi" }
    $assets = foreach ($package in $packages) {
        $item = Get-Item -LiteralPath $package
        @{ name=$item.Name; size=$item.Length; digest=('sha256:' + (Get-FileHash -LiteralPath $package -Algorithm SHA256).Hash.ToLowerInvariant()) }
    }
    $manifest = @{ tag_name="v$version"; assets=@($assets) } | ConvertTo-Json -Depth 4
    [IO.File]::WriteAllText((Join-Path $base 'latest.json'), $manifest)
} finally {
    Pop-Location
}
