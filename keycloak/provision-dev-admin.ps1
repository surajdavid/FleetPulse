$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $repoRoot '.env'
if (-not (Test-Path -LiteralPath $envFile)) { throw 'Copy .env.example to .env and set local credentials first.' }
foreach ($line in Get-Content -LiteralPath $envFile) {
    if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') { Set-Item -Path "Env:$($matches[1])" -Value $matches[2] }
}
$required = @('KEYCLOAK_ADMIN_USERNAME','KEYCLOAK_ADMIN_PASSWORD','FLEETPULSE_API_ADMIN_USERNAME','FLEETPULSE_API_ADMIN_PASSWORD')
foreach ($name in $required) { if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($name))) { throw "Missing $name in .env" } }
$base = 'http://localhost:8081'
$token = Invoke-RestMethod -Method Post -Uri "$base/realms/master/protocol/openid-connect/token" -ContentType 'application/x-www-form-urlencoded' -Body @{
    client_id = 'admin-cli'; grant_type = 'password'; username = $env:KEYCLOAK_ADMIN_USERNAME; password = $env:KEYCLOAK_ADMIN_PASSWORD
}
$headers = @{ Authorization = "Bearer $($token.access_token)" }
$apiName = [uri]::EscapeDataString($env:FLEETPULSE_API_ADMIN_USERNAME)
$usersUrl = "$base/admin/realms/fleetpulse/users?username=$apiName&exact=true"
$users = Invoke-RestMethod -Method Get -Uri $usersUrl -Headers $headers
$user = $users | Where-Object { $_.username -ceq $env:FLEETPULSE_API_ADMIN_USERNAME } | Select-Object -First 1
if (-not $user) {
    $body = @{ username = $env:FLEETPULSE_API_ADMIN_USERNAME; firstName = 'FleetPulse'; lastName = 'Administrator'; email = 'fleetpulse-platform-admin@fleetpulse.local'; emailVerified = $true; enabled = $true; credentials = @(@{ type = 'password'; value = $env:FLEETPULSE_API_ADMIN_PASSWORD; temporary = $false }) } | ConvertTo-Json -Depth 6
    Invoke-RestMethod -Method Post -Uri "$base/admin/realms/fleetpulse/users" -Headers $headers -ContentType 'application/json; charset=utf-8' -Body ([System.Text.Encoding]::UTF8.GetBytes($body)) | Out-Null
    $users = Invoke-RestMethod -Method Get -Uri $usersUrl -Headers $headers
    $user = $users | Where-Object { $_.username -ceq $env:FLEETPULSE_API_ADMIN_USERNAME } | Select-Object -First 1
}
if (-not $user) { throw 'Could not find or create the FleetPulse API administrator.' }
$role = Invoke-RestMethod -Method Get -Uri "$base/admin/realms/fleetpulse/roles/platform%3Aadmin" -Headers $headers
$assigned = Invoke-RestMethod -Method Get -Uri "$base/admin/realms/fleetpulse/users/$($user.id)/role-mappings/realm" -Headers $headers
if (-not ($assigned | Where-Object { $_.id -eq $role.id })) {
    $roleBody = ConvertTo-Json -InputObject ([object[]]@($role)) -Depth 6
    Invoke-RestMethod -Method Post -Uri "$base/admin/realms/fleetpulse/users/$($user.id)/role-mappings/realm" -Headers $headers -ContentType 'application/json; charset=utf-8' -Body ([System.Text.Encoding]::UTF8.GetBytes($roleBody)) | Out-Null
}
Write-Output 'FleetPulse API administrator provisioned with the platform:admin role.'
