@echo off
chcp 65001 >nul
cd /d "%~dp0"
where py >nul 2>nul
if %errorlevel%==0 (py -3 loa_raid_app.py) else (python loa_raid_app.py)
if errorlevel 1 pause
