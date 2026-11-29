@echo off
cd /d "%~dp0"
echo [1/2] Python kutuphaneleri kuruluyor...
python -m pip install -r "%~dp0requirements.txt"
if not exist "%~dp0apps.json" (
    echo [2/2] Ornek apps.json olusturuluyor...
    copy "%~dp0apps.example.json" "%~dp0apps.json" >nul
)
echo Kurulum tamamlandi! Baslatmak icin baslat.bat dosyasina cift tiklayin.
pause
