@echo off
title GitHub Initial Push - watch7-nav
color 0A

cd /d "%~dp0"

echo ========================================================
echo    UPLOAD PERTAMA KALI KE GITHUB (watch7-nav)
echo ========================================================

:: Cek dan set identitas Git jika belum diatur di PC
git config user.name >nul 2>&1 || git config user.name "Reza Fansuri"
git config user.email >nul 2>&1 || git config user.email "rezafansuri@users.noreply.github.com"

:: Buat .gitignore agar file sementara tidak ikut ter-upload
if not exist .gitignore (
    (
        echo .gradle/
        echo build/
        echo app/build/
        echo local.properties
        echo *.apk
    ) > .gitignore
)

echo [1/5] Inisialisasi Git...
git init

echo [2/5] Menambahkan semua file proyek...
git add .

echo [3/5] Membuat commit pertama...
git commit -m "Initial commit: NavWatch7 Galaxy Watch 7 app"

echo [4/5] Mengatur branch main & remote origin...
git branch -M main
git remote remove origin >nul 2>&1
git remote add origin https://github.com/rezafansuri/watch7-nav.git

echo [5/5] Mengunggah ke GitHub...
git push -u origin main

echo.
echo ========================================================
echo SELESAI! Silakan cek tab Actions di GitHub untuk build APK.
echo ========================================================
pause