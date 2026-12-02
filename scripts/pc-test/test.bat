@echo off
rem ToB test builds: start once and leave this window open (it never touches your own server).
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0test.ps1"
pause
