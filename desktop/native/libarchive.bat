@echo off
if "%1"=="--help" (
  echo Fetches libarchive 3.8.11 and zlib 1.4 from their official releases, checks the SHA-256, and builds archive.dll for x64 Windows
  echo with VS 2022 Build Tools ^(MSVC, static CRT, static zlib for compressed .zip, no other codecs: RAR4/RAR5 read needs none^).
  echo Output: desktop\src\main\resources\native\archive.dll ^(not committed, packaged with :desktop^).
  echo Runs at low priority, no window. Not part of build.cmd.
  exit /b 0
)
set VER=3.8.11
set SHA=900fe9fc7237c2b04f090f3c3648de8fe597525771f5035016537ce2d667d12b
set ZVER=1.4
set ZSHA=02dd159783677a749c04adbdd02b55b8a2bcc7e054f51b76b549199a916ad584
set BT=C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools
if not exist "%BT%\VC\Auxiliary\Build\vcvars64.bat" (echo VS 2022 Build Tools with the C++ workload not found & exit /b 2)
call "%BT%\VC\Auxiliary\Build\vcvars64.bat" >nul
set PATH=%BT%\Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin;%BT%\Common7\IDE\CommonExtensions\Microsoft\CMake\Ninja;%PATH%
set W=%~dp0..\build\libarchive
if not exist "%W%" mkdir "%W%"
if not exist "%W%\libarchive-%VER%.tar.gz" curl.exe -sSL -o "%W%\libarchive-%VER%.tar.gz" https://github.com/libarchive/libarchive/releases/download/v%VER%/libarchive-%VER%.tar.gz
if errorlevel 1 exit /b 1
for /f "skip=1 tokens=*" %%h in ('certutil -hashfile "%W%\libarchive-%VER%.tar.gz" SHA256') do if not defined GOT set GOT=%%h
if /i not "%GOT%"=="%SHA%" (echo SHA-256 mismatch: %GOT% & del "%W%\libarchive-%VER%.tar.gz" & exit /b 3)
if not exist "%W%\src\libarchive-%VER%" (mkdir "%W%\src" & "%SystemRoot%\System32\tar.exe" -xzf "%W%\libarchive-%VER%.tar.gz" -C "%W%\src")
if errorlevel 1 exit /b 1
if not exist "%W%\zlib-%ZVER%.tar.gz" curl.exe -sSL -o "%W%\zlib-%ZVER%.tar.gz" https://github.com/madler/zlib/releases/download/v%ZVER%/zlib-%ZVER%.tar.gz
if errorlevel 1 exit /b 1
for /f "skip=1 tokens=*" %%h in ('certutil -hashfile "%W%\zlib-%ZVER%.tar.gz" SHA256') do if not defined ZGOT set ZGOT=%%h
if /i not "%ZGOT%"=="%ZSHA%" (echo SHA-256 mismatch: %ZGOT% & del "%W%\zlib-%ZVER%.tar.gz" & exit /b 3)
if not exist "%W%\src\zlib-%ZVER%" "%SystemRoot%\System32\tar.exe" -xzf "%W%\zlib-%ZVER%.tar.gz" -C "%W%\src"
if errorlevel 1 exit /b 1
set ZOPTS=-DZLIB_BUILD_SHARED=OFF -DZLIB_BUILD_STATIC=ON -DZLIB_BUILD_TESTING=OFF -DCMAKE_INSTALL_PREFIX=%W%\zlib -DCMAKE_BUILD_TYPE=Release -DCMAKE_POLICY_DEFAULT_CMP0091=NEW -DCMAKE_MSVC_RUNTIME_LIBRARY=MultiThreaded
start "" /b /wait /low cmd /c "cmake -S %W%\src\zlib-%ZVER% -B %W%\zout -G Ninja %ZOPTS% && cmake --build %W%\zout -j 3 && cmake --install %W%\zout"
if errorlevel 1 exit /b 1
set ZLIB=
for %%f in ("%W%\zlib\lib\*.lib") do set ZLIB=%%f
if not defined ZLIB (echo The static zlib was not built & exit /b 1)
set WF=%W:\=/%
set ZLIB=%ZLIB:\=/%
set OPTS=-DBUILD_SHARED_LIBS=ON -DENABLE_TEST=OFF -DENABLE_TAR=OFF -DENABLE_CPIO=OFF -DENABLE_CAT=OFF -DENABLE_UNZIP=OFF -DENABLE_ZLIB=ON -DZLIB_INCLUDE_DIR=%WF%/zlib/include -DZLIB_LIBRARY=%ZLIB% -DENABLE_BZip2=OFF -DENABLE_LZMA=OFF -DENABLE_ZSTD=OFF -DENABLE_LZ4=OFF -DENABLE_LIBB2=OFF -DENABLE_LIBXML2=OFF -DENABLE_EXPAT=OFF -DENABLE_PCREPOSIX=OFF -DENABLE_PCRE2POSIX=OFF -DENABLE_OPENSSL=OFF -DENABLE_NETTLE=OFF -DENABLE_MBEDTLS=OFF -DENABLE_ICONV=OFF -DCMAKE_BUILD_TYPE=Release -DCMAKE_POLICY_DEFAULT_CMP0091=NEW -DCMAKE_MSVC_RUNTIME_LIBRARY=MultiThreaded
start "" /b /wait /low cmd /c "cmake -S %W%\src\libarchive-%VER% -B %W%\out -G Ninja %OPTS% && cmake --build %W%\out --target archive -j 3"
if errorlevel 1 exit /b 1
if not exist "%~dp0..\src\main\resources\native" mkdir "%~dp0..\src\main\resources\native"
copy /y "%W%\out\bin\archive.dll" "%~dp0..\src\main\resources\native\archive.dll" >nul
