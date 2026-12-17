@ECHO OFF
REM Run a bash script inside the MozillaBuild (MSYS2) shell non-interactively.
REM Usage: run-mach.cmd <script.sh>   (script runs with cwd = Firefox source dir)
SET MOZILLABUILD=F:\mozilla-build\
REM The Firefox tree to run in (TREE) and mach's state folder (STATE): F:\kiwifox\local.conf
FOR /F "usebackq tokens=1,* delims==" %%A IN ("F:\kiwifox\local.conf") DO (
  IF "%%A"=="TREE" SET KIWI_TREE=%%B
  IF "%%A"=="STATE" SET MOZBUILD_STATE_PATH=%%B
)
SET USE_MINTTY=0
SET MOZCONFIG=F:\kiwifox\mozconfig
SET CHERE_INVOKING=1
REM No emulator needed: this makes bootstrap skip AVD creation (fails on Windows without a system image)
SET ANDROID_AVD_PATH=%MOZBUILD_STATE_PATH%\avd
CD /D "%KIWI_TREE%"
%MOZILLABUILD%msys2\msys2_shell.cmd -no-start -defterm -full-path -here -c "bash %1"
