@echo off
setlocal
cd /d "%~dp0.."
java -Xms256m -Xmx1024m -jar "ruoyi-admin\target\ruoyi-admin.jar"
exit /b %ERRORLEVEL%
