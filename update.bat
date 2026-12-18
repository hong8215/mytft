@echo off
chcp 65001 >nul
rem MyTFT 업데이트: 최신 통계 데이터 수집 후 APK 빌드
cd /d "%~dp0"
echo === 1. 통계 데이터 수집 ===
node tools\collect.mjs %*
if errorlevel 1 goto :fail
echo.
echo === 2. APK 빌드 ===
powershell -NoProfile -ExecutionPolicy Bypass -File tools\build.ps1
if errorlevel 1 goto :fail
echo.
echo 완료. 생성된 MyTFT-날짜.apk 파일을 휴대폰에 설치하세요.
pause
exit /b 0
:fail
echo 실패했습니다. 위 메시지를 확인하세요.
pause
exit /b 1
