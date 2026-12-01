@echo off
chcp 65001 >nul
rem Asentaa Hemman vuokratuolilaskurin tälle koneelle ja tekee pikakuvakkeet työpöydälle ja Käynnistä-valikkoon.
set "SRC=%~dp0"
set "DEST=%LOCALAPPDATA%\Programs\HemmaLaskuri"
if not exist "%SRC%HemmaLaskuri.exe" (
  echo HemmaLaskuri.exe puuttuu. Pura ensin koko zip-tiedosto ja aja Asenna.cmd puretusta kansiosta.
  pause
  exit /b 1
)
taskkill /im HemmaLaskuri.exe /f >nul 2>&1
if not exist "%DEST%" mkdir "%DEST%"
copy /y "%SRC%HemmaLaskuri.exe" "%DEST%\" >nul
if exist "%SRC%hemma-asetukset.json" copy /y "%SRC%hemma-asetukset.json" "%DEST%\" >nul
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$d='%DEST%'; Get-ChildItem $d | Unblock-File;" ^
  "$w=New-Object -ComObject WScript.Shell;" ^
  "foreach($p in @([Environment]::GetFolderPath('Desktop'), [Environment]::GetFolderPath('Programs'))){" ^
  "  $l=$w.CreateShortcut((Join-Path $p 'Hemman vuokratuolilaskuri.lnk')); $l.TargetPath=(Join-Path $d 'HemmaLaskuri.exe'); $l.WorkingDirectory=$d; $l.IconLocation=(Join-Path $d 'HemmaLaskuri.exe')+',0'; $l.Save() }"
echo.
echo Valmis. Hemman vuokratuolilaskuri on asennettu ja kuvake on työpöydällä.
start "" "%DEST%\HemmaLaskuri.exe"
timeout /t 4 >nul
