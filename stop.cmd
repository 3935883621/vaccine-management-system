@echo off
setlocal
rem Usage: stop.cmd [backend|frontend|all] (defaults to all)
call "%~dp0server.cmd" stop %*
exit /b %errorlevel%
