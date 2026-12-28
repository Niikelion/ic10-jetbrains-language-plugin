<#
.SYNOPSIS
Regenerates src/main/resources/data from a local Stationeers installation.

.DESCRIPTION
Runs the game headless from a temporary folder that links to the installed game files, so the
installation, saves and settings are left alone. Steam has to be running.

.EXAMPLE
./tools/data-extractor/extract.ps1 -GameDir "C:\Program Files (x86)\Steam\steamapps\common\Stationeers"
#>
param(
    [Parameter(Mandatory = $true)][string]$GameDir,
    [string]$OutputDir,
    [int]$TimeoutSeconds = 600
)
$ErrorActionPreference = 'Stop'
if (-not $OutputDir) { $OutputDir = Join-Path $PSScriptRoot '..\..\src\main\resources\data' }

$bepInExUrl = 'https://github.com/BepInEx/BepInEx/releases/download/v5.4.23.6/BepInEx_win_x64_5.4.23.6.zip'
$bepInExHash = '6c57a714a892efb4e9e1fef63d608a3391f30ec984031c465404e4ee381a0755'
$steamAppId = '544550'

if (-not (Test-Path (Join-Path $GameDir 'rocketstation.exe'))) { throw "Stationeers not found in $GameDir" }
if (Get-Process rocketstation -ErrorAction SilentlyContinue) { throw 'Close Stationeers first' }

$work = Join-Path ([IO.Path]::GetTempPath()) ('ic10-data-extractor-' + [guid]::NewGuid().ToString('N'))
$game = Join-Path $work 'game'
$result = Join-Path $work 'result'
$links = @()
$process = $null
try {
    New-Item -ItemType Directory -Force $game, $result | Out-Null

    $zip = Join-Path $work 'bepinex.zip'
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    (New-Object Net.WebClient).DownloadFile($bepInExUrl, $zip)
    if ((Get-FileHash $zip -Algorithm SHA256).Hash -ne $bepInExHash) { throw 'BepInEx checksum mismatch' }
    Expand-Archive $zip $game

    foreach ($name in 'rocketstation_Data', 'MonoBleedingEdge') {
        $link = Join-Path $game $name
        New-Item -ItemType Junction -Path $link -Target (Join-Path $GameDir $name) | Out-Null
        $links += $link
    }
    Copy-Item (Join-Path $GameDir 'rocketstation.exe'), (Join-Path $GameDir 'UnityPlayer.dll') $game
    [IO.File]::WriteAllText((Join-Path $game 'steam_appid.txt'), $steamAppId)

    $project = Join-Path $work 'project'
    New-Item -ItemType Directory $project | Out-Null
    Copy-Item (Join-Path $PSScriptRoot 'DataExtractor.csproj'), (Join-Path $PSScriptRoot 'Plugin.cs') $project
    dotnet build $project -c Release -o (Join-Path $game 'BepInEx\plugins') --nologo -v quiet `
        "-p:ManagedDir=$(Join-Path $GameDir 'rocketstation_Data\Managed')" `
        "-p:BepInExCoreDir=$(Join-Path $game 'BepInEx\core')"
    if ($LASTEXITCODE -ne 0) { throw 'Failed to build the extractor' }

    $env:IC10_EXTRACT_OUTPUT = $result
    $process = Start-Process (Join-Path $game 'rocketstation.exe') -WorkingDirectory $game -PassThru `
        -ArgumentList '-batchmode', '-nographics', '-logFile', "`"$(Join-Path $work 'player.log')`""
    if (-not $process.WaitForExit($TimeoutSeconds * 1000)) { throw "The game did not finish within $TimeoutSeconds seconds" }

    $errorFile = Join-Path $result 'error'
    if (Test-Path $errorFile) { throw [IO.File]::ReadAllText($errorFile) }
    if (-not (Test-Path (Join-Path $result 'done'))) { throw 'The game exited before the data was exported' }

    New-Item -ItemType Directory -Force $OutputDir | Out-Null
    Copy-Item (Join-Path $result '*.json') $OutputDir -Force
    Write-Host "Data written to $([IO.Path]::GetFullPath($OutputDir))"
}
catch {
    foreach ($log in 'player.log', 'game\BepInEx\LogOutput.log') {
        $path = Join-Path $work $log
        if (Test-Path $path) { Write-Host "--- $log"; Get-Content $path -Tail 40 | Write-Host }
    }
    throw
}
finally {
    $env:IC10_EXTRACT_OUTPUT = $null
    if ($process -and -not $process.HasExited) { $process.Kill(); $process.WaitForExit() }
    # Remove the links themselves first: a recursive delete could follow them into the installed game.
    foreach ($link in $links) { [IO.Directory]::Delete($link, $false) }
    if (Test-Path $work) { Remove-Item $work -Recurse -Force -Confirm:$false -ErrorAction SilentlyContinue }
}
