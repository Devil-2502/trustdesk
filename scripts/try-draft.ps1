# Thử AI soạn câu trả lời trên dữ liệu mẫu (cần stack đang chạy và GEMINI_API_KEY trong .env).
# Chạy: powershell -ExecutionPolicy Bypass -File .\scripts\try-draft.ps1

$base = "http://localhost:8080"
$root = Split-Path $PSScriptRoot -Parent
$xlsxType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

$reg = @{ email = "draft-$(Get-Random)@example.com"; password = "matkhau123"; tenantName = "Acme Draft Demo" } | ConvertTo-Json
$token = (Invoke-RestMethod -Method Post "$base/api/auth/register" -ContentType "application/json" -Body $reg).accessToken
$h = @{ Authorization = "Bearer $token" }

Get-ChildItem (Join-Path $root "samples\policies\0*.md") | ForEach-Object {
    & curl.exe -s -H "Authorization: Bearer $token" -F "file=@$($_.FullName);type=text/markdown" "$base/api/documents" | Out-Null
}
$sample = Join-Path $root "samples\questionnaires\sample-vendor-security-questionnaire.xlsx"
$q = (& curl.exe -s -H "Authorization: Bearer $token" -F "file=@$sample;type=$xlsxType" "$base/api/questionnaires/upload") | ConvertFrom-Json
$map = @{ sheetName = "Questionnaire"; questionColumn = "B"; answerColumn = "C"; startRow = 4 } | ConvertTo-Json
Invoke-RestMethod -Method Put "$base/api/questionnaires/$($q.id)/mapping" -ContentType "application/json" -Body $map -Headers $h | Out-Null
# Claim SOC 2 lấy từ policy mẫu: báo cáo kỳ 1/2025 - 6/2025, coi là còn hiệu lực 12 tháng sau kỳ báo cáo
$claim = @{ held = $true; validUntil = "2026-06-30"; evidence = "SOC 2 Type II report, period Jan-Jun 2025" } | ConvertTo-Json
Invoke-RestMethod -Method Put "$base/api/claims/SOC2" -ContentType "application/json" -Body $claim -Headers $h | Out-Null

$questions = @((Invoke-RestMethod "$base/api/questionnaires/$($q.id)/questions" -Headers $h) | ForEach-Object { $_ })

# Câu dễ, câu "gần đúng" (12 vs 14 ký tự), hai câu cố ý không có trong policy, và SOC 2
$pick = "multi-factor", "minimum length of 12", "web application firewall", "security breach", "SOC 2"
foreach ($keyword in $pick) {
    $question = $questions | Where-Object { $_.text -like "*$keyword*" } | Select-Object -First 1
    try {
        $d = Invoke-RestMethod -Method Post "$base/api/questionnaires/$($q.id)/questions/$($question.id)/draft" -Headers $h
        Write-Host "`n[$($question.location)] $($question.text)" -ForegroundColor Cyan
        Write-Host "  $($d.answerType) / confidence $($d.confidence) / $($d.status)"
        Write-Host "  $($d.answer)"
        $d.citations | ForEach-Object { Write-Host "    + [$($_.heading)] `"$($_.quote)`"" -ForegroundColor Green }
        $d.warnings | ForEach-Object { Write-Host "    ! $_" -ForegroundColor Yellow }
        $d.rejectedCitations | ForEach-Object { Write-Host "    - REJECTED: $($_.reason): `"$($_.quote)`"" -ForegroundColor Red }
    } catch {
        $code = "no response"; $detail = $_.ErrorDetails.Message
        if ($_.Exception.Response) {
            $code = [int]$_.Exception.Response.StatusCode
            # PowerShell 5.1 không luôn điền ErrorDetails: đọc thẳng body của response
            if (-not $detail) {
                $reader = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
                $detail = $reader.ReadToEnd()
            }
        }
        Write-Host "`n[$($question.location)] failed: HTTP $code $detail" -ForegroundColor Red
    }
}
