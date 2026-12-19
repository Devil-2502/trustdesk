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

# --- Tenant isolation ---
$tokenA = $registered.accessToken
$otherEmail = "smoke-b-$(Get-Random)@example.com"
$tokenB = $null
try { $tokenB = (Post-Json "/api/auth/register" @{ email = $otherEmail; password = $password; tenantName = "Other Corp" }).accessToken } catch {}
$headersA = @{ Authorization = "Bearer $tokenA" }
$headersB = @{ Authorization = "Bearer $tokenB" }

$qA = $null
try {
    $qA = Post-Json "/api/questionnaires" @{ name = "Secret of A" } $headersA
    Post-Json "/api/questionnaires" @{ name = "Second of A" } $headersA | Out-Null
    Post-Json "/api/questionnaires" @{ name = "Only of B" } $headersB | Out-Null
} catch {}
Check "Create questionnaires in two tenants" ($qA -and $qA.id)

$listA = @(); $listB = @()
# Windows PowerShell 5.1 returns a JSON array as one object; piping unrolls it.
try { $listA = @((Invoke-RestMethod "$base/api/questionnaires" -Headers $headersA) | ForEach-Object { $_ }) } catch {}
try { $listB = @((Invoke-RestMethod "$base/api/questionnaires" -Headers $headersB) | ForEach-Object { $_ }) } catch {}
Check "Tenant A sees only its 2 questionnaires" ($listA.Count -eq 2)
Check "Tenant B sees only its 1 questionnaire" ($listB.Count -eq 1 -and $listB[0].name -eq "Only of B")
Check "Tenant B gets 404 for tenant A's questionnaire" ((Get-Status { Invoke-RestMethod "$base/api/questionnaires/$($qA.id)" -Headers $headersB }) -eq 404)

# --- Excel import (sample file: 42 questions in sheet "Questionnaire", column B, from row 4) ---
$sample = (Resolve-Path (Join-Path $PSScriptRoot "..\samples\questionnaires\sample-vendor-security-questionnaire.xlsx")).Path
$xlsxType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
$uploaded = $null
try { $uploaded = (& curl.exe -s -H "Authorization: Bearer $tokenA" -F "file=@$sample;type=$xlsxType" "$base/api/questionnaires/upload") | ConvertFrom-Json } catch {}
Check "Upload sample Excel questionnaire" ($uploaded -and $uploaded.status -eq "UPLOADED")

$preview = $null
try { $preview = Invoke-RestMethod "$base/api/questionnaires/$($uploaded.id)/preview?sheet=Questionnaire&rows=5" -Headers $headersA } catch {}
Check "Preview lists sheets and columns" ($preview -and ($preview.sheets -contains "Questionnaire") -and ($preview.columns -contains "B"))

$mapping = $null
try {
    $mapBody = @{ sheetName = "Questionnaire"; questionColumn = "B"; answerColumn = "C"; startRow = 4 } | ConvertTo-Json
    $mapping = Invoke-RestMethod -Method Put -Uri "$base/api/questionnaires/$($uploaded.id)/mapping" -ContentType "application/json" -Body $mapBody -Headers $headersA
} catch {}
Check "Mapping extracts 42 questions" ($mapping -and $mapping.questionCount -eq 42)

$questions = @()
try { $questions = @((Invoke-RestMethod "$base/api/questionnaires/$($uploaded.id)/questions" -Headers $headersA) | ForEach-Object { $_ }) } catch {}
Check "Questions keep their Excel position" ($questions.Count -eq 42 -and $questions[0].location -eq "Questionnaire!C5")

Check "Tenant B gets 404 for tenant A's file preview" ((Get-Status { Invoke-RestMethod "$base/api/questionnaires/$($uploaded.id)/preview" -Headers $headersB }) -eq 404)

# --- Answer + export (writes back into the original file) ---
$answered = $null
try {
    $answerBody = @{ answer = "Yes" } | ConvertTo-Json
    $answered = Invoke-RestMethod -Method Put -Uri "$base/api/questionnaires/$($uploaded.id)/questions/$($questions[0].id)/answer" -ContentType "application/json" -Body $answerBody -Headers $headersA
} catch {}
Check "Answer a question manually (status DRAFT)" ($answered -and $answered.answer -eq "Yes" -and $answered.status -eq "DRAFT")

$exportPath = Join-Path $PSScriptRoot "..\data\smoke-export.xlsx"
New-Item -ItemType Directory -Force -Path (Split-Path $exportPath) | Out-Null
$exportOk = $false
try {
    Invoke-WebRequest "$base/api/questionnaires/$($uploaded.id)/export" -Headers $headersA -OutFile $exportPath -UseBasicParsing
    $head = [System.IO.File]::ReadAllBytes($exportPath)[0..1]
    $exportOk = ($head[0] -eq 0x50 -and $head[1] -eq 0x4B)   # "PK" = a real .xlsx (zip) file
} catch {}
Check "Export returns the filled .xlsx (saved to data\smoke-export.xlsx)" $exportOk

Check "Tenant B gets 404 when exporting tenant A's file" ((Get-Status { Invoke-RestMethod "$base/api/questionnaires/$($uploaded.id)/export" -Headers $headersB }) -eq 404)

# --- Knowledge base (needs doc-service; embeddings need GEMINI_API_KEY but are optional) ---
$policy = (Resolve-Path (Join-Path $PSScriptRoot "..\samples\policies\02-access-control-policy.md")).Path
$doc = $null
try { $doc = (& curl.exe -s -H "Authorization: Bearer $tokenA" -F "file=@$policy;type=text/markdown" "$base/api/documents") | ConvertFrom-Json } catch {}
Check "Upload a policy: split into 8 chunks" ($doc -and $doc.chunkCount -eq 8 -and $doc.title -eq "Access Control Policy")
if ($doc -and -not $doc.embedded) { Write-Host "       (no embeddings: $($doc.embeddingError))" -ForegroundColor Yellow }

$chunks = @()
try { $chunks = @((Invoke-RestMethod "$base/api/documents/$($doc.id)/chunks" -Headers $headersA) | ForEach-Object { $_ }) } catch {}
Check "Chunks keep their headings" ($chunks.Count -eq 8 -and $chunks[3].heading -eq "Access Control Policy > 3. Authentication")

Check "Tenant B gets 404 for tenant A's document" ((Get-Status { Invoke-RestMethod "$base/api/documents/$($doc.id)/chunks" -Headers $headersB }) -eq 404)

$found = $null
try { $found = Invoke-RestMethod "$base/api/search?q=$([uri]::EscapeDataString('Is MFA required for administrative access?'))" -Headers $headersA } catch {}
Check "Search finds the MFA section first" ($found -and $found.results.Count -gt 0 -and $found.results[0].heading -eq "Access Control Policy > 3. Authentication")
if ($found) { Write-Host "       (vector search: $($found.vectorSearch))" -ForegroundColor DarkGray }

$foundB = $null
try { $foundB = Invoke-RestMethod "$base/api/search?q=MFA" -Headers $headersB } catch {}
Check "Tenant B's search sees none of tenant A's chunks" ($foundB -and $foundB.results.Count -eq 0)

Write-Host ""
if ($script:failed) { Write-Host "Some checks FAILED" -ForegroundColor Red; exit 1 }
Write-Host "All checks passed" -ForegroundColor Green
