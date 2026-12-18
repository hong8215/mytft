# MyTFT 서명 키 비밀번호 바꾸기
# 사용법: PowerShell에서  powershell -ExecutionPolicy Bypass -File tools\change-key-password.ps1
# - 키(서명) 자체는 바뀌지 않으므로 기존 사용자 업데이트에는 영향이 없습니다
# - 새 비밀번호는 tools\keystore.local 에 저장되고 git에는 올라가지 않습니다
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$ks = Join-Path $root "tools\mytft.keystore"
$pwFile = Join-Path $root "tools\keystore.local"
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { (Get-ChildItem "C:\Program Files\Microsoft" -Directory -Filter "jdk-17*" | Select-Object -First 1).FullName }
$keytool = Join-Path $jdk "bin\keytool.exe"
if (-not (Test-Path $ks)) { throw "서명 키가 없습니다: $ks" }
if (-not (Test-Path $pwFile)) { throw "현재 비밀번호 파일이 없습니다: $pwFile" }

function Read-Plain($prompt) {
    $sec = Read-Host $prompt -AsSecureString
    $b = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
    try { [Runtime.InteropServices.Marshal]::PtrToStringBSTR($b) } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b) }
}
$p1 = Read-Plain "새 비밀번호 (12자 이상)"
$p2 = Read-Plain "새 비밀번호 한 번 더"
if ($p1 -ne $p2) { throw "두 번 입력한 비밀번호가 다릅니다." }
if ($p1.Length -lt 12) { throw "12자 이상으로 정해 주세요." }

Copy-Item $ks "$ks.before-password-change" -Force   # 실패에 대비한 임시 사본
$env:FW_OLD = (Get-Content $pwFile -Raw).Trim()
$env:FW_NEW = $p1
try {
    & $keytool -storepasswd -keystore $ks -storepass:env FW_OLD -new:env FW_NEW
    if ($LASTEXITCODE) { throw "keytool 비밀번호 변경 실패" }
    & $keytool -list -keystore $ks -storepass:env FW_NEW | Out-Null
    if ($LASTEXITCODE) { throw "새 비밀번호로 키를 열지 못했습니다" }
    [IO.File]::WriteAllText($pwFile, $p1, (New-Object Text.UTF8Encoding $false))
    Remove-Item "$ks.before-password-change" -Force
    Write-Host "완료: 비밀번호를 바꿨습니다. 바뀐 키 파일을 백업 위치에 다시 복사해 주세요." -ForegroundColor Green
} catch {
    Copy-Item "$ks.before-password-change" $ks -Force
    Remove-Item "$ks.before-password-change" -Force
    throw
} finally {
    Remove-Item Env:FW_OLD, Env:FW_NEW -ErrorAction SilentlyContinue
}
