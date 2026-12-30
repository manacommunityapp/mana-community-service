<#
.SYNOPSIS
  Securely configure GitHub Actions Repository Variables & Secrets for the
  Karate live smoke suite (`karate-smoke`) in
  manacommunityapp/mana-community-service using the `manadb` database.

.DESCRIPTION
  Prompts for non-secret connection details and masked passwords, verifies
  the admin login against KARATE_BASE_URL (unless -SkipLoginCheck is set),
  and uploads values directly to GitHub via `gh` without writing secrets to
  disk or terminal history.

  Notes:
  - KARATE_BASE_URL MUST include `/api` (e.g. https://<backend>/api).
  - The backend behind KARATE_BASE_URL must point to the same `manadb`
    database as KARATE_DB_URL (application-dev.yaml defaults to `manacommunitydev`).
  - `DbUtils.java` executes unqualified SQL, so `?currentSchema=manacommunity`
    is appended when a schema is provided.
  - GitHub-hosted `ubuntu-latest` runners cannot connect to localhost/127.0.0.1
    or firewalled private Postgres ports.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts\setup-karate-secrets.ps1
  powershell -ExecutionPolicy Bypass -File scripts\setup-karate-secrets.ps1 -TriggerSmoke
#>
param(
  [string]$Repo = "manacommunityapp/mana-community-service",
  [string]$DbName = "manadb",
  [string]$DbSchema = "manacommunity",
  [string]$Ref = "develop",
  [switch]$SkipLoginCheck,
  [switch]$TriggerSmoke
)

$ErrorActionPreference = "Stop"

if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
  throw "GitHub CLI (gh) is required. Install it and run 'gh auth login' first."
}

function Read-PlainPassword {
  param([string]$Prompt)
  $sec = Read-Host -Prompt $Prompt -AsSecureString
  $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
  try {
    return [Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
  } finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
  }
}

function Set-GhSecretStdin {
  param([string]$Name, [string]$Value)
  $Value | gh secret set $Name --repo $Repo
  if ($LASTEXITCODE -ne 0) { throw "Failed to set secret $Name" }
}

function Set-GhVar {
  param([string]$Name, [string]$Value)
  gh variable set $Name --repo $Repo --body $Value
  if ($LASTEXITCODE -ne 0) { throw "Failed to set variable $Name" }
}

function Read-WithDefault {
  param([string]$Prompt, [string]$Default)
  $label = if ($Default) { "$Prompt [$Default]" } else { $Prompt }
  $val = (Read-Host $label).Trim()
  if (-not $val) { return $Default }
  return $val
}

Write-Host "Configuring Karate live smoke settings on $Repo (target DB: $DbName)" -ForegroundColor Yellow
Write-Host "IMPORTANT: Ensure the backend at KARATE_BASE_URL uses '$DbName' (not 'manacommunitydev')." -ForegroundColor DarkYellow
Write-Host ""

# 1. API Base URL (Karate expects /api suffix)
$baseUrl = (Read-WithDefault -Prompt "KARATE_BASE_URL (must include /api)" -Default "https://resident.dev.manacommunityhub.com/api").TrimEnd("/")
if ($baseUrl -notmatch "/api$") {
  Write-Warning "KARATE_BASE_URL '$baseUrl' does not end with '/api'. Karate appends paths like '/auth/login' directly to baseUrl."
}

# 2. PostgreSQL connection for manadb
Write-Host ""
Write-Host "=== PostgreSQL Connection ($DbName) ===" -ForegroundColor Cyan
$dbHost = Read-Host "DB Host (reachable from GitHub ubuntu-latest, NOT localhost)"
$dbHost = $dbHost.Trim()
if (-not $dbHost) { throw "DB Host is required." }
if ($dbHost -in @("localhost", "127.0.0.1", "::1")) {
  Write-Warning "DB Host '$dbHost' is NOT reachable from GitHub-hosted ubuntu-latest runners. You will need a reachable host/firewall rule, SSH tunnel in ci.yml, or a self-hosted runner."
}
$dbPort = Read-WithDefault -Prompt "DB Port" -Default "5432"
$dbNameInput = Read-WithDefault -Prompt "DB Name" -Default $DbName
$dbSchemaInput = Read-WithDefault -Prompt "DB Schema (leave blank for default)" -Default $DbSchema
$dbUser = Read-WithDefault -Prompt "KARATE_DB_USER" -Default "postgres"
$dbPassword = Read-PlainPassword "KARATE_DB_PASSWORD"
if (-not $dbPassword) { throw "KARATE_DB_PASSWORD is required." }

$dbUrl = "jdbc:postgresql://${dbHost}:${dbPort}/${dbNameInput}"
if ($dbSchemaInput) {
  $dbUrl = "${dbUrl}?currentSchema=${dbSchemaInput}"
}

# 3. Seeded community & admin account
Write-Host ""
Write-Host "=== Karate Test Community & Admin ===" -ForegroundColor Cyan
$communityId = Read-WithDefault -Prompt "KARATE_COMMUNITY_ID" -Default "1"
$inviteCode = Read-WithDefault -Prompt "KARATE_INVITE_CODE" -Default "TESTINVITE"
$adminId = (Read-Host "KARATE_ADMIN_IDENTIFIER (email or phone)").Trim()
if (-not $adminId) { throw "KARATE_ADMIN_IDENTIFIER is required." }
$adminPassword = Read-PlainPassword "KARATE_ADMIN_PASSWORD"
if (-not $adminPassword) { throw "KARATE_ADMIN_PASSWORD is required." }

# 4. Optional API login verification before uploading
if (-not $SkipLoginCheck) {
  Write-Host "`nVerifying admin login against $baseUrl/auth/login ..." -ForegroundColor Cyan
  $body = @{ identifier = $adminId; password = $adminPassword } | ConvertTo-Json
  try {
    $res = Invoke-RestMethod -Method Post -Uri "$baseUrl/auth/login" -ContentType "application/json" -Body $body
  } catch {
    $serverMsg = ""
    if ($_.Exception.Response) {
      try {
        $reader = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
        $rawBody = $reader.ReadToEnd()
        $reader.Dispose()
        if ($rawBody) {
          try {
            $parsed = $rawBody | ConvertFrom-Json
            $serverMsg = if ($parsed.message) { $parsed.message } elseif ($parsed.error) { $parsed.error } else { $rawBody }
          } catch {
            $serverMsg = $rawBody
          }
        }
      } catch {}
      throw "Login failed (HTTP $([int]$_.Exception.Response.StatusCode)): $serverMsg"
    }
    throw
  }
  $data = if ($res.data) { $res.data } else { $res }
  $token = if ($data.token) { $data.token } else { $data.accessToken }
  if (-not $token) { throw "Login succeeded but no JWT was returned for $adminId" }

  try {
    $me = Invoke-RestMethod -Uri "$baseUrl/users/me" -Headers @{ Authorization = "Bearer $token" }
    Write-Host "Admin login verified: email=$($me.email) | role=$($me.role) | communityId=$($me.communityId) | communityName=$($me.communityName)" -ForegroundColor Green
    if ($me.communityId -and ([string]$me.communityId -ne [string]$communityId)) {
      Write-Warning "You entered KARATE_COMMUNITY_ID=$communityId, but this admin belongs to communityId=$($me.communityId)."
    }
  } catch {
    Write-Host "Admin login verified (could not read /users/me)." -ForegroundColor Green
  }
}

# 5. Summary (non-secret values only)
Write-Host ""
Write-Host "Uploading to $Repo :" -ForegroundColor Cyan
Write-Host "  KARATE_BASE_URL     = $baseUrl"
Write-Host "  KARATE_DB_URL       = $dbUrl"
Write-Host "  KARATE_DB_USER      = $dbUser"
Write-Host "  KARATE_COMMUNITY_ID = $communityId"
Write-Host "  KARATE_INVITE_CODE  = $inviteCode"
Write-Host "  Secrets             = KARATE_DB_PASSWORD, KARATE_ADMIN_IDENTIFIER, KARATE_ADMIN_PASSWORD"

# 6. Upload variables & secrets
Set-GhVar -Name "KARATE_BASE_URL" -Value $baseUrl
Set-GhVar -Name "KARATE_DB_URL" -Value $dbUrl
Set-GhVar -Name "KARATE_DB_USER" -Value $dbUser
Set-GhVar -Name "KARATE_COMMUNITY_ID" -Value $communityId
Set-GhVar -Name "KARATE_INVITE_CODE" -Value $inviteCode

Set-GhSecretStdin -Name "KARATE_DB_PASSWORD" -Value $dbPassword
Set-GhSecretStdin -Name "KARATE_ADMIN_IDENTIFIER" -Value $adminId
Set-GhSecretStdin -Name "KARATE_ADMIN_PASSWORD" -Value $adminPassword

Write-Host "`nDone! All KARATE_* variables and secrets uploaded to $Repo." -ForegroundColor Green

if ($TriggerSmoke) {
  Write-Host "Triggering ci.yml (karate_tag=smoke) on ref '$Ref'..." -ForegroundColor Cyan
  gh workflow run ci.yml --repo $Repo --ref $Ref -f karate_tag=smoke
  if ($LASTEXITCODE -ne 0) { throw "Failed to trigger ci.yml" }
}
