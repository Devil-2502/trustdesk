# Smoke test for the auth API. Run while `docker compose up` is running:
#   powershell -ExecutionPolicy Bypass -File .\scripts\smoke-test.ps1

$base = "http://localhost:8080"
$email = "smoke-$(Get-Random)@example.com"
$password = "matkhau123"
$script:failed = $false

function Check($name, $ok) {
    if ($ok) { Write-Host "[PASS] $name" -ForegroundColor Green }
    else     { Write-Host "[FAIL] $name" -ForegroundColor Red; $script:failed = $true }
}

# Returns the HTTP status code of a request, whether it succeeds or fails.
function Get-Status([scriptblock]$request) {
    try {
        & $request | Out-Null
        return 200
    } catch {
        $response = $_.Exception.Response
        if ($response) { return [int]$response.StatusCode }
        Write-Host "Cannot reach the API. Is 'docker compose up' running?" -ForegroundColor Yellow
        exit 1
    }
}

function Post-Json($path, $body, $headers = @{}) {
    Invoke-RestMethod -Method Post -Uri "$base$path" -ContentType "application/json" `
        -Body ($body | ConvertTo-Json) -Headers $headers
}

Write-Host "Testing $base with $email`n"

# 1. Health is public
Check "GET /api/health is public" ((Get-Status { Invoke-RestMethod "$base/api/health" }) -eq 200)

# 2. Register returns a token
$registered = $null
try { $registered = Post-Json "/api/auth/register" @{ email = $email; password = $password; tenantName = "Smoke Corp" } } catch {}
Check "POST /api/auth/register returns a token" ($registered -and $registered.accessToken)

# 3. /api/me works with the token
$me = $null
if ($registered) {
    try { $me = Invoke-RestMethod "$base/api/me" -Headers @{ Authorization = "Bearer $($registered.accessToken)" } } catch {}
}
Check "GET /api/me returns OWNER of 'Smoke Corp'" ($me -and $me.email -eq $email -and $me.role -eq "OWNER" -and $me.tenantName -eq "Smoke Corp")

# 4. /api/me without a token is 401
Check "GET /api/me without token returns 401" ((Get-Status { Invoke-RestMethod "$base/api/me" }) -eq 401)

# 5. /api/me with a fake token is 401
Check "GET /api/me with fake token returns 401" ((Get-Status { Invoke-RestMethod "$base/api/me" -Headers @{ Authorization = "Bearer fake.token.value" } }) -eq 401)

# 6. Wrong password is 401
Check "Login with wrong password returns 401" ((Get-Status { Post-Json "/api/auth/login" @{ email = $email; password = "wrong-password" } }) -eq 401)

# 7. Correct login returns a token
$login = $null
try { $login = Post-Json "/api/auth/login" @{ email = $email; password = $password } } catch {}
Check "Login with correct password returns a token" ($login -and $login.accessToken)

# 8. Registering the same email again is 409
Check "Registering the same email again returns 409" ((Get-Status { Post-Json "/api/auth/register" @{ email = $email; password = $password; tenantName = "Again" } }) -eq 409)

# 9. Invalid input is 400
Check "Register with short password returns 400" ((Get-Status { Post-Json "/api/auth/register" @{ email = "x-$(Get-Random)@example.com"; password = "123"; tenantName = "X" } }) -eq 400)

Write-Host ""
if ($script:failed) { Write-Host "Some checks FAILED" -ForegroundColor Red; exit 1 }
Write-Host "All checks passed" -ForegroundColor Green
