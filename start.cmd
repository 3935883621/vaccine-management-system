@echo off
setlocal
rem Usage: start.cmd [backend|frontend|all] (defaults to all)
call "%~dp0server.cmd" start %*
exit /b %errorlevel%
