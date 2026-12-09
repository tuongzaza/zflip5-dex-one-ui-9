param(
    [string]$Serial,
    [string]$Adb = 'adb'
)

$device = @()
if ($Serial) { $device = @('-s', $Serial) }

$start = Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot '../app/src/main/assets/start-cover-rotation.sh')
($start -replace "`r", '') | & $Adb @device shell -T sh -s
exit $LASTEXITCODE
