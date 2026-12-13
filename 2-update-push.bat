@echo off
title GitHub Update Push - watch7-nav
color 0B

cd /d "%~dp0"

echo ========================================================
echo    UPDATE KODE KE GITHUB (watch7-nav)
echo ========================================================

set /p COMMIT_MSG="Masukkan catatan update (atau tekan Enter untuk default): "
if "%COMMIT_MSG%"=="" set COMMIT_MSG=Update NavWatch7 %date% %time:~0,5%

echo.
echo [1/3] Memeriksa perubahan file...
git add .

echo [2/3] Menyimpan commit: "%COMMIT_MSG%"
git commit -m "%COMMIT_MSG%"

echo [3/3] Mengirim update ke GitHub...
git push origin main

echo.
echo ========================================================
echo UPDATE TERKIRIM! GitHub Actions otomatis mulai build APK.
echo ========================================================
pause