@echo off
REM ============================================================
REM  Sync CampusNet-AHU to GitHub.
REM  登录凭据已写入 Windows 凭据管理器(git:https://github.com),
REM  正常情况下不会再弹登录窗口; 若提示认证失败, 执行:
REM    git-credential-manager github login --device
REM ============================================================
cd /d "%~dp0"
git push origin main
echo.
if errorlevel 1 (
  echo Push FAILED. Check network / sign-in, then run this again.
) else (
  echo Push OK. GitHub branch main is now up to date.
)
pause
