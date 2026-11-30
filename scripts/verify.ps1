# Local verification runner (Windows / PowerShell).
#
# Runs the mandatory verification stages for this repository. The entity leak
# guard is a mandatory stage: if it fails, the whole run aborts with a non-zero
# exit code so that a leak cannot reach a pull request regardless of operator
# diligence.
#
# Configuration:
#   ENEIK_LEAK_GUARD_ENABLED  (default: 1) set to 0 to disable the guard stage.
#                             Disabling it prints an explicit warning that
#                             anonymisation is unenforced.
#   ENEIK_VERIFY_LOG          (default: verify-run.log) path of the run log.

$ErrorActionPreference = 'Stop'

$RootDir = Split-Path -Parent $PSScriptRoot
Set-Location $RootDir

$LeakGuardEnabled = if ($env:ENEIK_LEAK_GUARD_ENABLED) { $env:ENEIK_LEAK_GUARD_ENABLED } else { '1' }
$VerifyLog = if ($env:ENEIK_VERIFY_LOG) { $env:ENEIK_VERIFY_LOG } else { 'verify-run.log' }

function Write-Log([string]$Message) {
    Write-Host $Message
    Add-Content -Path $VerifyLog -Value $Message
}

Set-Content -Path $VerifyLog -Value ''
Write-Log "[verify] start $(Get-Date -AsUTC -Format 'yyyy-MM-ddTHH:mm:ssZ')"

# --- Stage 1: entity leak guard (mandatory) --------------------------------
if ($LeakGuardEnabled -eq '1') {
    Write-Log '[verify] stage: entity-leak-guard (mandatory)'
    $ReportFile = [System.IO.Path]::GetTempFileName()
    python scripts/entity_leak_guard.py --root . --report $ReportFile
    if ($LASTEXITCODE -ne 0) {
        Write-Log '[verify] FAIL: entity-leak-guard detected a leak; aborting run'
        if ((Test-Path $ReportFile) -and ((Get-Item $ReportFile).Length -gt 0)) {
            Write-Log '[verify] guard report:'
            Get-Content $ReportFile | ForEach-Object { Write-Log $_ }
        }
        Remove-Item -Force $ReportFile -ErrorAction SilentlyContinue
        exit 1
    }
    $Scanned = 'unknown'
    try {
        $Data = Get-Content -Raw $ReportFile | ConvertFrom-Json
        if ($null -ne $Data.scanned_artifacts) { $Scanned = $Data.scanned_artifacts }
        elseif ($null -ne $Data.scanned) { $Scanned = $Data.scanned }
    } catch {
        $Scanned = 'unknown'
    }
    Write-Log "[verify] PASS: entity-leak-guard scanned_artifacts=$Scanned"
    Remove-Item -Force $ReportFile -ErrorAction SilentlyContinue
} else {
    Write-Log '[verify] WARNING: entity leak guard stage is DISABLED (ENEIK_LEAK_GUARD_ENABLED=0).'
    Write-Log '[verify] WARNING: anonymisation is UNENFORCED for this run.'
}

# --- Stage 2: backend tests -------------------------------------------------
Write-Log '[verify] stage: backend-tests'
mvn -q clean test
if ($LASTEXITCODE -ne 0) {
    Write-Log '[verify] FAIL: backend-tests'
    exit 1
}
Write-Log '[verify] PASS: backend-tests'

Write-Log "[verify] done $(Get-Date -AsUTC -Format 'yyyy-MM-ddTHH:mm:ssZ')"
