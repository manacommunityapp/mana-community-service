<#
.SYNOPSIS
  One-command DEV setup & verification script for Karate live smoke on
  manacommunityapp/mana-community-service (and optional Playwright/Synthetic
  triggers on manacommunityapp/mana-community-automation).

.DESCRIPTION
  Pre-fills all known non-secret DEV values and prompts ONLY for the two
  masked passwords:
    - KARATE_DB_PASSWORD
    - KARATE_ADMIN_PASSWORD

  Steps performed automatically:
    1. Verifies `gh` CLI authentication.
    2. Checks TCP reachability to the DEV RDS host on port 5432.
    3. Checks DEV API health (waits cleanly if returning 502 during restart).
    4. Prompts ONLY for the two passwords (masked, never written to disk).
    5. Optionally tests the PostgreSQL connection if `psql` is installed.
    6. Verifies admin login via /api/auth/login (shows exact server error)
       and reads /api/users/me to confirm role & communityId.
    7. Uploads all KARATE_* variables and secrets to GitHub Actions.
    8. Triggers ci.yml (karate_tag=smoke) on develop (unless -NoTrigger).
    9. Optionally triggers synthetic-monitoring.yml + playwright-nightly.yml
       on mana-community-automation (-AlsoRunPlaywright).
   10. Optionally watches the Karate CI run until completion (-Watch).

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts\setup-dev-all.ps1
  powershell -ExecutionPolicy Bypass -File scripts\setup-dev-all.ps1 -AlsoRunPlaywright -Watch
  powershell -ExecutionPolicy Bypass -File scripts\setup-dev-all.ps1 -DbName manadb -AdminIdentifier "admin@example.com"
#>
param(
  [string]$ServiceRepo = "manacommunityapp/mana-community-service",
  [string]$AutomationRepo = "manacommunityapp/mana-community-automation",
  [string]$ApiBase = "https://resident.dev.manacommunityhub.com/api",
  [string]$DbHost = "ls-9b5efe37e932da08be2afae8659d38d33fb80db6.cxsae4ecw3l4.ap-south-1.rds.amazonaws.com",
  [int]$DbPort = 5432,
  [string]$DbName = "manacommunitydev",
  [string]$DbSchema = "manacommunity",
  [string]$DbUser = "manauser",
  [int]$CommunityId = 9,
  [string]$InviteCode = "TESTINVITE",
  [string]$AdminIdentifier = "9632587410",
  [string]$Ref = "develop",
  [string]$KarateMethod = "smoke",
  [switch]$NoTrigger,
  [switch]$AlsoRunPlaywright,
  [switch]$Watch,
  [switch]$SkipDbTest,
  [switch]$UseManualCommunityId
)

$ErrorActionPreference = "Stop"
$ApiBase = $ApiBase.TrimEnd("/")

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
  param([string]$Repo, [string]$Name, [string]$Value)
  $Value | gh secret set $Name --repo $Repo
  if ($LASTEXITCODE -ne 0) { throw "Failed to set secret $Name on $Repo" }
}

function Set-GhVar {
  param([string]$Repo, [string]$Name, [string]$Value)
  gh variable set $Name --repo $Repo --body $Value
  if ($LASTEXITCODE -ne 0) { throw "Failed to set variable $Name on $Repo" }
}

Write-Host "=== Mana Community DEV Automation Setup ===" -ForegroundColor Yellow
Write-Host "Service Repo : $ServiceRepo ($Ref)"
Write-Host "API Base     : $ApiBase"
Write-Host "DB Target    : ${DbHost}:${DbPort}/${DbName} (schema: $(if ($DbSchema) { $DbSchema } else { 'default' }), user: $DbUser)"
Write-Host "Admin ID     : $AdminIdentifier | Community ID: $CommunityId | Invite: $InviteCode"
Write-Host ""

# 1. Check GitHub CLI
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
  throw "GitHub CLI (gh) is required. Install it and run 'gh auth login' first."
}
gh auth status 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) {
  throw "GitHub CLI is not authenticated. Run 'gh auth login' first."
}
Write-Host "[1/8] gh CLI authenticated." -ForegroundColor Green

# 2. Check RDS TCP reachability
$tcpOk = Test-NetConnection -ComputerName $DbHost -Port $DbPort -InformationLevel Quiet
if (-not $tcpOk) {
  throw "Cannot reach ${DbHost}:${DbPort} over TCP. Check RDS security group / network."
}
Write-Host "[2/8] RDS TCP reachable (${DbHost}:${DbPort})." -ForegroundColor Green

# 3. Check DEV API health (wait cleanly if restarting with 502)
$maxWaitSeconds = 180
$waited = 0
$apiReady = $false
while (-not $apiReady -and $waited -le $maxWaitSeconds) {
  try {
    $null = Invoke-WebRequest -Uri "$ApiBase/users/me" -UseBasicParsing -TimeoutSec 10 -ErrorAction Stop
    $apiReady = $true
  } catch {
    $code = if ($_.Exception.Response) { [int]$_.Exception.Response.StatusCode } else { 0 }
    if ($code -in @(401, 403)) {
      $apiReady = $true
    } elseif ($code -eq 502 -or $code -eq 503 -or $code -eq 0) {
      Write-Host "      API returned HTTP $code (likely restarting); waiting 10s... ($waited/${maxWaitSeconds}s)" -ForegroundColor DarkYellow
      Start-Sleep -Seconds 10
      $waited += 10
    } else {
      Write-Warning "Unexpected HTTP $code from $ApiBase/users/me; continuing."
      $apiReady = $true
    }
  }
}
if (-not $apiReady) {
  throw "DEV API at $ApiBase did not become ready within ${maxWaitSeconds}s."
}
Write-Host "[3/8] DEV API is up ($ApiBase)." -ForegroundColor Green

# 4. Prompt ONLY for passwords (masked)
Write-Host ""
Write-Host "[4/8] Enter DEV passwords (input is hidden, never saved to disk):" -ForegroundColor Cyan
$dbPassword = Read-PlainPassword "  KARATE_DB_PASSWORD (for '$DbUser' on '$DbName')"
if (-not $dbPassword) { throw "KARATE_DB_PASSWORD is required." }
$adminPassword = Read-PlainPassword "  KARATE_ADMIN_PASSWORD (for '$AdminIdentifier')"
if (-not $adminPassword) { throw "KARATE_ADMIN_PASSWORD is required." }

# 5. Optional PostgreSQL login check via psql (if installed)
if (-not $SkipDbTest -and (Get-Command psql -ErrorAction SilentlyContinue)) {
  $prevPgPwd = $env:PGPASSWORD
  try {
    $env:PGPASSWORD = $dbPassword
    $schemaCheck = if ($DbSchema) {
      "SET search_path TO $DbSchema; SELECT count(*) FROM information_schema.tables WHERE table_schema = '$DbSchema';"
    } else {
      "SELECT current_database();"
    }
    $psqlOut = & psql "host=$DbHost port=$DbPort dbname=$DbName user=$DbUser connect_timeout=10 sslmode=prefer" -t -A -c $schemaCheck 2>&1
    if ($LASTEXITCODE -ne 0) {
      throw "PostgreSQL connection test failed for '$DbUser' on '${DbHost}:${DbPort}/${DbName}': $psqlOut"
    }
    Write-Host "[5/8] PostgreSQL connection verified (result: $($psqlOut -join ' '))." -ForegroundColor Green
  } finally {
    if ($null -eq $prevPgPwd) { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue } else { $env:PGPASSWORD = $prevPgPwd }
  }
} else {
  Write-Host "[5/8] Skipped psql check ($(if ($SkipDbTest) { '-SkipDbTest set' } else { 'psql not installed' }))." -ForegroundColor DarkGray
}

# 6. Verify admin login and read /users/me
$body = @{ identifier = $AdminIdentifier; password = $adminPassword } | ConvertTo-Json
try {
  $res = Invoke-RestMethod -Method Post -Uri "$ApiBase/auth/login" -ContentType "application/json" -Body $body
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
    throw "Admin login failed (HTTP $([int]$_.Exception.Response.StatusCode)): $serverMsg"
  }
  throw
}
$data = if ($res.data) { $res.data } else { $res }
$token = if ($data.token) { $data.token } else { $data.accessToken }
if (-not $token) { throw "Login succeeded but no JWT token was returned for '$AdminIdentifier'." }

$effectiveCommunityId = $CommunityId
try {
  $me = Invoke-RestMethod -Uri "$ApiBase/users/me" -Headers @{ Authorization = "Bearer $token" }
  Write-Host "[6/8] Admin login verified: email=$($me.email) | role=$($me.role) | communityId=$($me.communityId) | communityName=$($me.communityName)" -ForegroundColor Green
  if ($me.communityId -and (-not $UseManualCommunityId) -and ([int]$me.communityId -ne $CommunityId)) {
    Write-Host "      Auto-syncing KARATE_COMMUNITY_ID from $CommunityId -> $($me.communityId) (pass -UseManualCommunityId to keep $CommunityId)." -ForegroundColor DarkYellow
    $effectiveCommunityId = [int]$me.communityId
  }
} catch {
  Write-Host "[6/8] Admin login verified (could not read /users/me; keeping communityId=$effectiveCommunityId)." -ForegroundColor Green
}

# 7. Upload all KARATE_* Variables and Secrets
$dbUrl = "jdbc:postgresql://${DbHost}:${DbPort}/${DbName}"
if ($DbSchema) {
  $dbUrl = "${dbUrl}?currentSchema=${DbSchema}"
}

Set-GhVar -Repo $ServiceRepo -Name "KARATE_BASE_URL" -Value $ApiBase
Set-GhVar -Repo $ServiceRepo -Name "KARATE_DB_URL" -Value $dbUrl
Set-GhVar -Repo $ServiceRepo -Name "KARATE_DB_USER" -Value $DbUser
Set-GhVar -Repo $ServiceRepo -Name "KARATE_COMMUNITY_ID" -Value ([string]$effectiveCommunityId)
Set-GhVar -Repo $ServiceRepo -Name "KARATE_INVITE_CODE" -Value $InviteCode

Set-GhSecretStdin -Repo $ServiceRepo -Name "KARATE_DB_PASSWORD" -Value $dbPassword
Set-GhSecretStdin -Repo $ServiceRepo -Name "KARATE_ADMIN_IDENTIFIER" -Value $AdminIdentifier
Set-GhSecretStdin -Repo $ServiceRepo -Name "KARATE_ADMIN_PASSWORD" -Value $adminPassword

# Clear plaintext password references in memory
$dbPassword = $null
$adminPassword = $null
$token = $null

Write-Host "[7/8] Uploaded all KARATE_* variables & secrets to $ServiceRepo." -ForegroundColor Green
Write-Host "      KARATE_BASE_URL     = $ApiBase"
Write-Host "      KARATE_DB_URL       = $dbUrl"
Write-Host "      KARATE_DB_USER      = $DbUser"
Write-Host "      KARATE_COMMUNITY_ID = $effectiveCommunityId"
Write-Host "      KARATE_INVITE_CODE  = $InviteCode"

# 8. Trigger CI workflows
if ($NoTrigger) {
  Write-Host "[8/8] Skipping workflow trigger (-NoTrigger)." -ForegroundColor DarkGray
  exit 0
}

Write-Host "[8/8] Triggering ci.yml (karate_tag=$KarateMethod) on $ServiceRepo ($Ref)..." -ForegroundColor Cyan
gh workflow run ci.yml --repo $ServiceRepo --ref $Ref -f karate_tag=$KarateMethod
if ($LASTEXITCODE -ne 0) { throw "Failed to trigger ci.yml on $ServiceRepo" }

if ($AlsoRunPlaywright) {
  Write-Host "      Triggering synthetic-monitoring.yml on $AutomationRepo (main)..." -ForegroundColor Cyan
  gh workflow run synthetic-monitoring.yml --repo $AutomationRepo --ref main
  Write-Host "      Triggering playwright-nightly.yml on $AutomationRepo (main, require_live_api=true)..." -ForegroundColor Cyan
  gh workflow run playwright-nightly.yml --repo $AutomationRepo --ref main -f require_live_api=true
}

if ($Watch) {
  Start-Sleep -Seconds 5
  $runId = gh run list --repo $ServiceRepo --workflow ci.yml --branch $Ref --limit 1 --json databaseId --jq ".[0].databaseId"
  if ($runId) {
    Write-Host "Watching CI run $runId ..." -ForegroundColor Cyan
    gh run watch $runId --repo $ServiceRepo --exit-status
  }
}

Write-Host "`nDone!" -ForegroundColor Green
