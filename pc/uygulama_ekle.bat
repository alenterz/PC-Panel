@echo off
cd /d "%~dp0"
set "PYW=%LOCALAPPDATA%\Python\pythoncore-3.15-64\pythonw.exe"
if exist "%PYW%" (
    start "" "%PYW%" "%~dp0uygulama_ekle.py"
) else (
    start "" pythonw "%~dp0uygulama_ekle.py"
)
