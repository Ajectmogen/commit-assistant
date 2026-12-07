param([string]$Repo = ".")
# 把 git diff 发给本地服务，把生成的提交信息复制到剪贴板。
$ErrorActionPreference = "Stop"
try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch { }

Set-Location -LiteralPath $Repo
git rev-parse --is-inside-work-tree *> $null
if ($LASTEXITCODE -ne 0) {
    Write-Host "[x] $Repo 不是一个 git 仓库" -ForegroundColor Red
    exit 1
}

$diff = (git diff --cached --no-color | Out-String)
$scopeName = "暂存区"
if ([string]::IsNullOrWhiteSpace($diff)) {
    $diff = (git diff --no-color | Out-String)
    $scopeName = "工作区（还没 git add）"
}
if ([string]::IsNullOrWhiteSpace($diff)) {
    Write-Host "[x] 这个仓库没有未提交的改动" -ForegroundColor Red
    exit 1
}

Write-Host "[1/3] 读到 $scopeName 的 diff，$($diff.Length) 个字符"
$body = @{ diff = $diff } | ConvertTo-Json -Compress
$bytes = [System.Text.Encoding]::UTF8.GetBytes($body)
Write-Host "[2/3] 发给 http://localhost:8099/api/commit ..."

try {
    $resp = Invoke-WebRequest -Uri "http://localhost:8099/api/commit" -Method Post `
        -Body $bytes -ContentType "application/json; charset=utf-8" -TimeoutSec 180 -UseBasicParsing
    # PowerShell 5.1 会把没有 charset 的 JSON 当 ISO-8859-1 解，中文全乱；这里自己按 UTF-8 解字节
    $text = [System.Text.Encoding]::UTF8.GetString($resp.RawContentStream.ToArray())
    $r = $text | ConvertFrom-Json
} catch {
    Write-Host "[x] 连不上 8099。先双击 run-mock.bat 或 run-ollama.bat 把服务起起来，再回来跑这个。" -ForegroundColor Red
    Write-Host "    $($_.Exception.Message)"
    exit 1
}

Write-Host "[3/3] 好了"
Write-Host ""
Write-Host "  $($r.message)" -ForegroundColor Green
Write-Host ""
Write-Host "  合法=$($r.valid)  模型=$($r.model)  耗时=$($r.elapsedMs)ms  文件数=$($r.context.fileCount)  压缩比=$($r.context.compressionRatio)"
if ($r.errors -and $r.errors.Count -gt 0) {
    Write-Host "  校验器意见：" -ForegroundColor Yellow
    foreach ($e in $r.errors) { Write-Host "    - $e" -ForegroundColor Yellow }
}
try {
    Set-Clipboard -Value $r.message
    Write-Host "  已复制到剪贴板 → 到 IDEA 的提交框里 Ctrl+V" -ForegroundColor Cyan
} catch {
}