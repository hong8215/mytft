# MyTFT APK 빌드 (원본: FreeWorld TFT) (Gradle 없이 Android SDK 도구만 사용)
# 사용법: powershell -ExecutionPolicy Bypass -File tools\build.ps1
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$app = Join-Path $root "app"
$out = Join-Path $root "build"

# ---- 도구 위치 ----
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$bt = Get-ChildItem (Join-Path $sdk "build-tools") -Directory | Sort-Object Name -Descending | Select-Object -First 1
$platform = Get-ChildItem (Join-Path $sdk "platforms") -Directory | Sort-Object Name -Descending | Select-Object -First 1
if (-not $bt -or -not $platform) { throw "Android SDK(build-tools, platforms)를 찾지 못했습니다: $sdk" }
$androidJar = Join-Path $platform.FullName "android.jar"
$aapt2 = Join-Path $bt.FullName "aapt2.exe"
$d8 = Join-Path $bt.FullName "d8.bat"
$zipalign = Join-Path $bt.FullName "zipalign.exe"
$apksigner = Join-Path $bt.FullName "apksigner.bat"
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { (Get-ChildItem "C:\Program Files\Microsoft" -Directory -Filter "jdk-17*" | Select-Object -First 1).FullName }
if (-not $jdk) { throw "JDK 17을 찾지 못했습니다" }
$env:JAVA_HOME = $jdk
$env:Path = "$jdk\bin;$env:Path"
$javac = Join-Path $jdk "bin\javac.exe"
$jar = Join-Path $jdk "bin\jar.exe"
$keytool = Join-Path $jdk "bin\keytool.exe"

# ---- 앱 이름 (데이터 날짜는 앱 안에 표시. 데이터는 매일 자동 갱신) ----
$date = (Get-Content (Join-Path $app "data.properties") | Where-Object { $_ -like "dataDate=*" }) -replace "dataDate=", ""
$valuesDir = Join-Path $app "src\main\res\values"
$buildTime = Get-Date -Format "yyMMdd_HHmm"   # 앱 안 설정에 보이는 빌드 시각 (예: 261217_1301)
$strings = "<?xml version=`"1.0`" encoding=`"utf-8`"?>`n<resources>`n    <string name=`"app_name`">MyTFT</string>`n    <string name=`"build_time`">$buildTime</string>`n</resources>`n"
[IO.File]::WriteAllText((Join-Path $valuesDir "strings.xml"), $strings, (New-Object Text.UTF8Encoding $false))
# 앱 버전 번호: yyMMdd*100 + 시*4 + 15분 칸 (예: 12/18 14:20 → 26121857). 배포할 때마다 커져야 함
# (예전 yyMMddHH 방식은 같은 시간대에 두 번 배포하면 번호가 같아져 「새 버전」 띠가 안 떠서 바꿈)
$now = Get-Date
$versionCode = [int]($now.ToString("yyMMdd")) * 100 + $now.Hour * 4 + [math]::Floor($now.Minute / 15)
# 같은 15분 안에 또 배포해도 겹치지 않게: 마지막 배포 번호(app.json code)보다 작거나 같으면 +1
try { $last = [int]((Get-Content (Join-Path $PSScriptRoot "..\app.json") -Raw -Encoding UTF8 | ConvertFrom-Json).code); if ($versionCode -le $last) { $versionCode = $last + 1 } } catch {}
# 화면에 보이는 버전 이름 = 업데이트 노트(assets/updates.json) 맨 위 판의 ver (예: 1.3.0, 옷픽과 같은 앞.가운데.끝)
#  versionCode 는 위 날짜·시각 번호 그대로 (업데이트 확인용). ver 가 없으면 예전처럼 데이터 날짜
$versionName = $date
try { $ver = ((Get-Content (Join-Path $app "src\main\assets\updates.json") -Raw -Encoding UTF8 | ConvertFrom-Json).updates[0].ver); if ($ver -match '^\d+\.\d+\.\d+$') { $versionName = $ver } } catch {}
Write-Host "버전 $versionName (판 $versionCode)"

# 앱에 넣는 데이터를 나눈 모양으로: data.json(가벼운 본 파일) + comps_detail.json(조합 상세) — tools\split.mjs
#  data 가지에서 받은 전부 든 data.json 이면 여기서 나눔. 짝이 안 맞으면 멈춤 (상세 화면이 비는 APK 를 만들지 않게)
& node (Join-Path $PSScriptRoot "split.mjs") --assets
if ($LASTEXITCODE) { throw "assets 데이터 나누기 실패" }

Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$out\classes", "$out\dex" | Out-Null

Write-Host "[1/5] 리소스 컴파일"
& $aapt2 compile --dir (Join-Path $app "src\main\res") -o "$out\res.zip"
if ($LASTEXITCODE) { throw "aapt2 compile 실패" }
& $aapt2 link -o "$out\base.apk" -I $androidJar --manifest (Join-Path $app "src\main\AndroidManifest.xml") --rename-manifest-package com.hongsj.mytft `
    --min-sdk-version 26 --target-sdk-version 35 `
    --version-code $versionCode --version-name $versionName "$out\res.zip"
if ($LASTEXITCODE) { throw "aapt2 link 실패" }

Write-Host "[2/5] 자바 컴파일"
$srcs = Get-ChildItem (Join-Path $app "src\main\java") -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& $javac --release 11 -encoding UTF-8 -nowarn -classpath $androidJar -d "$out\classes" @srcs
if ($LASTEXITCODE) { throw "javac 실패" }

Write-Host "[3/5] DEX 변환"
& $jar cf "$out\classes.jar" -C "$out\classes" .
& $d8 --release --min-api 26 --lib $androidJar --output "$out\dex" "$out\classes.jar"
if ($LASTEXITCODE) { throw "d8 실패" }

Write-Host "[4/5] APK 묶기"
Copy-Item "$out\base.apk" "$out\unsigned.apk"
Push-Location "$out\dex"; & $jar uf "$out\unsigned.apk" classes.dex; Pop-Location
# 에셋은 jar로 넣어야 경로 구분자가 '/'로 들어갑니다 (aapt2 -A 는 Windows에서 '\'를 씀)
& $jar uf "$out\unsigned.apk" -C (Join-Path $app "src\main") assets
& $zipalign -p -f 4 "$out\unsigned.apk" "$out\aligned.apk"
if ($LASTEXITCODE) { throw "zipalign 실패" }

Write-Host "[5/5] 서명"
# 서명 키와 비밀번호는 git에 올리지 않음 (둘 다 .gitignore)
#  - tools\mytft.keystore : 서명 키. 잃어버리면 기존 앱 위에 업데이트할 수 없으니 백업 필수
#  - tools\keystore.local     : 서명 비밀번호 한 줄 (tools\change-key-password.ps1 로 바꿈)
# 키가 없을 때 새 키를 만들지 않음: 다른 키로 서명한 APK는 기존 사용자 앱 위에 설치되지 않음
$ks = Join-Path $root "tools\mytft.keystore"
if (-not (Test-Path $ks)) { throw "서명 키(tools\mytft.keystore)가 없습니다. 백업해 둔 키를 이 위치에 복사하세요." }
$pwFile = Join-Path $root "tools\keystore.local"
if (-not (Test-Path $pwFile)) { throw "서명 비밀번호 파일(tools\keystore.local)이 없습니다." }
$final = Join-Path $root "MyTFT-$date.apk"
& $apksigner sign --ks $ks --ks-pass "file:$pwFile" --out $final "$out\aligned.apk"
if ($LASTEXITCODE) { throw "apksigner 실패" }
$size = [math]::Round((Get-Item $final).Length / 1MB, 2)
Write-Host "완료: $final ($size MB)"
