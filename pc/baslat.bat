@echo off
REM Eski calisan panel.py ve media_helper.py sureclerini kapatir ve yenisini baslatir
taskkill /F /IM pythonw.exe >nul 2>&1
taskkill /F /IM python.exe >nul 2>&1
cd /d "%~dp0"
set "PYW=%LOCALAPPDATA%\Python\pythoncore-3.15-64\pythonw.exe"
if exist "%PYW%" (
    start "" "%PYW%" "%~dp0panel.py"
) else (
    start "" pythonw "%~dp0panel.py"
)
