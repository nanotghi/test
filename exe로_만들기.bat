@echo off
chcp 65001 >nul
cd /d "%~dp0"
where py >nul 2>nul
if %errorlevel%==0 (set PY=py -3) else (set PY=python)
%PY% -m pip install pyinstaller
%PY% -m PyInstaller --onefile --console --name LoaRaidChecker loa_raid_app.py
echo.
echo Done: dist\LoaRaidChecker.exe
pause
