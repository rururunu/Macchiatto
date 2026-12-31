# This helper is bundled with the running version. Never execute commands from release notes.
$ErrorActionPreference = 'Stop'
$file = [IO.Path]::GetFullPath($env:MACCHIATTO_FILE)
$exe = [IO.Path]::GetFullPath($env:MACCHIATTO_EXE)
$root = [IO.Path]::GetDirectoryName($exe)
$folder = [IO.Path]::GetDirectoryName($file)
$portable = $file.EndsWith('.zip')
$ready = Join-Path $folder 'ready'
$parent = Get-Process -Id ([int]$env:MACCHIATTO_PID)
$parts = @('app','runtime','Macchiatto.exe')
function Move-AppPart([string]$from, [string]$to, [string]$part) {
    if ($parts -notcontains $part -or $from -notin @($root,$stage,$backup) -or $to -notin @($root,$stage,$backup)) {
        throw 'Invalid update path'
    }
    $source = [IO.Path]::GetFullPath((Join-Path $from $part))
    $target = [IO.Path]::GetFullPath((Join-Path $to $part))
    if ([IO.Path]::GetDirectoryName($source) -ne $from -or [IO.Path]::GetDirectoryName($target) -ne $to) {
        throw 'Invalid update target'
    }
    if ($part -eq 'Macchiatto.exe') { [IO.File]::Move($source,$target) }
    else { [IO.Directory]::Move($source,$target) }
}
function Assert-UpdateHash {
    $stream = [IO.File]::OpenRead($file)
    $sha = [Security.Cryptography.SHA256]::Create()
    try {
        $actual = [BitConverter]::ToString($sha.ComputeHash($stream)).Replace('-','')
        if ($actual -ne $env:MACCHIATTO_SHA) { throw 'Invalid update checksum' }
    } finally {
        $stream.Dispose()
        $sha.Dispose()
    }
}
Assert-UpdateHash
if ([IO.Path]::GetFileName($exe) -ne 'Macchiatto.exe' -or !(Test-Path -LiteralPath $exe -PathType Leaf)) {
    throw 'Missing launcher'
}
if ($portable) {
    if (!(Test-Path -LiteralPath (Join-Path $root 'app\portable'))) { throw 'Not a portable app' }
    $id = [guid]::NewGuid().ToString('N')
    $stage = Join-Path $root ('.update-' + $id)
    $backup = Join-Path $root ('.backup-' + $id)
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [IO.Compression.ZipFile]::ExtractToDirectory($file,$stage)
    foreach ($part in @('app\portable','app\Macchiatto.cfg','runtime\bin\server\jvm.dll','Macchiatto.exe')) {
        if (!(Test-Path -LiteralPath (Join-Path $stage $part) -PathType Leaf)) { throw 'Incomplete portable update' }
    }
    if (![IO.File]::ReadAllLines((Join-Path $stage 'app\Macchiatto.cfg')).Contains(('java-options=-Djpackage.app-version=' + $env:MACCHIATTO_VERSION))) {
        throw 'Incorrect application version'
    }
    [void][IO.Directory]::CreateDirectory($backup)
}
[IO.File]::WriteAllText($ready,'ready')
if (!$parent.WaitForExit(90000)) { throw 'Window still running' }
try {
    if ($portable) {
        $old = @()
        $new = @()
        try {
            foreach ($part in $parts) {
                Move-AppPart $root $backup $part
                $old += $part
            }
            foreach ($part in $parts) {
                Move-AppPart $stage $root $part
                $new += $part
            }
            [IO.Directory]::Delete($stage)
            Start-Process -FilePath $exe -WorkingDirectory $root
        } catch {
            foreach ($part in $new) { Move-AppPart $root $stage $part }
            foreach ($part in $old) { Move-AppPart $backup $root $part }
            throw
        }
    } else {
        Assert-UpdateHash
        $msi = Join-Path $env:SystemRoot 'System32\msiexec.exe'
        $quoted = [char]34 + $file + [char]34
        $process = Start-Process -FilePath $msi -ArgumentList @('/i',$quoted,'/passive','/norestart') -PassThru -Wait
        if ($process.ExitCode -notin @(0,3010)) { throw 'MSI installation failed' }
        Start-Process -FilePath $exe -WorkingDirectory $root
    }
    [IO.File]::Delete($file)
} catch {
    Write-Output $_
    Add-Type -AssemblyName System.Windows.Forms
    [void][System.Windows.Forms.MessageBox]::Show($env:MACCHIATTO_ERROR,'Macchiatto')
    if (Test-Path -LiteralPath $exe -PathType Leaf) { Start-Process -FilePath $exe -WorkingDirectory $root }
    exit 1
}
