@echo off
chcp 65001 >nul
rem Poistaa ohjelman ja pikakuvakkeet. Asetukset ja salasana jäävät kansioon %APPDATA%\HemmaLaskuri (poista käsin, jos haluat).
taskkill /im HemmaLaskuri.exe /f >nul 2>&1
rmdir /s /q "%LOCALAPPDATA%\Programs\HemmaLaskuri" 2>nul
rmdir /s /q "%LOCALAPPDATA%\HemmaLaskuri" 2>nul
powershell -NoProfile -Command "Remove-Item -ErrorAction SilentlyContinue (Join-Path ([Environment]::GetFolderPath('Desktop')) 'Hemman vuokratuolilaskuri.lnk'), (Join-Path ([Environment]::GetFolderPath('Programs')) 'Hemman vuokratuolilaskuri.lnk')"
echo Poistettu.
pause
