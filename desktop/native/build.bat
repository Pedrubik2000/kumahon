@echo off
if "%1"=="--help" (
  echo Builds hoshidicts_jni.dll for x64 Windows with VS 2022 Build Tools ^(MSVC, static CRT^).
  echo Output: desktop\src\main\resources\native\hoshidicts_jni.dll ^(not committed, packaged with :desktop^).
  echo Needs JAVA_HOME ^(default C:\dojo\apps\jdk17^). Runs at low priority, no window. Not part of build.cmd.
  exit /b 0
)
if "%JAVA_HOME%"=="" set JAVA_HOME=C:\dojo\apps\jdk17
set BT=C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools
if not exist "%BT%\VC\Auxiliary\Build\vcvars64.bat" (echo VS 2022 Build Tools with the C++ workload not found & exit /b 2)
call "%BT%\VC\Auxiliary\Build\vcvars64.bat" >nul
set PATH=%BT%\Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin;%BT%\Common7\IDE\CommonExtensions\Microsoft\CMake\Ninja;%PATH%
set OUT=%~dp0..\build\native
start "" /b /wait /low cmd /c "cmake -S %~dp0 -B %OUT% -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_POLICY_DEFAULT_CMP0091=NEW -DCMAKE_MSVC_RUNTIME_LIBRARY=MultiThreaded -DCMAKE_CXX_FLAGS="/Zc:__cplusplus /EHsc /utf-8 /bigobj" && cmake --build %OUT% --target hoshidicts_jni -j 3"
if errorlevel 1 exit /b 1
if not exist "%~dp0..\src\main\resources\native" mkdir "%~dp0..\src\main\resources\native"
copy /y "%OUT%\hoshidicts_jni.dll" "%~dp0..\src\main\resources\native\hoshidicts_jni.dll" >nul
