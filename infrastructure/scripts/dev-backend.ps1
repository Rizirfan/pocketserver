# Run PocketNode backend locally (Windows PowerShell)
$ErrorActionPreference = "Stop"
$root = Resolve-Path (Join-Path $PSScriptRoot "..\..\backend")
Set-Location $root

if (-not (Test-Path ".venv")) {
  python -m venv .venv
}

. .\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
if (-not (Test-Path ".env") -and (Test-Path ".env.example")) {
  Copy-Item .env.example .env
  Write-Host "Created backend/.env from .env.example - review it before production use."
}

python -m uvicorn app.main:app --host 0.0.0.0 --port 8443
