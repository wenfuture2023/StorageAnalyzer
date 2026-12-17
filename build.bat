@echo off
setlocal EnableDelayedExpansion
cd /d "%~dp0"

set "TOOLS=%~dp0..\..\toolchain"
set "JDK="
for /d %%D in ("%TOOLS%\jdk21\jdk-*") do set "JDK=%%D"
if not defined JDK set "JDK=%TOOLS%\jdk17\jdk-17.0.21.1+2"

if not exist "%JDK%\bin\javac.exe" (echo JDK missing: %JDK% & exit /b 1)
if not exist "toolbin" mkdir toolbin
if not exist "toolbin\aapt2.exe" copy /Y "%TOOLS%\aapt2.exe" toolbin\aapt2.exe >nul
if not exist "toolbin\r8.jar" copy /Y "%TOOLS%\r8.jar" toolbin\r8.jar >nul
if not exist "toolbin\apksig.jar" copy /Y "%TOOLS%\apksig.jar" toolbin\apksig.jar >nul
if not exist "toolbin\android.jar" copy /Y "%TOOLS%\android-all.jar" toolbin\android.jar >nul

if not exist "build" mkdir build
if not exist "build\gen" mkdir build\gen
if not exist "build\classes" mkdir build\classes
if not exist "build\dex" mkdir build\dex
if not exist "debug.jks" (
  "%JDK%\bin\keytool.exe" -genkeypair -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -keystore "debug.jks" -storepass android -keypass android -dname "CN=Android Debug,O=Android,C=US" >nul 2>&1
)

echo [1/7] aapt2 compile
toolbin\aapt2.exe compile --dir res -o build\res.flata || exit /b 1
echo [2/7] aapt2 link
toolbin\aapt2.exe link -o build\base.apk -I toolbin\android.jar --manifest AndroidManifest.xml build\res.flata --java build\gen --min-sdk-version 26 --target-sdk-version 34 --version-code 1 --version-name 1.0 || exit /b 1

echo [3/7] javac
"%JDK%\bin\javac.exe" -source 8 -target 8 -encoding UTF-8 -Xlint:-options -classpath "toolbin\android.jar" -d build\classes build\gen\com\example\storageanalyzer\R.java src\com\example\storageanalyzer\FsNode.java src\com\example\storageanalyzer\StorageScanner.java src\com\example\storageanalyzer\TreemapView.java src\com\example\storageanalyzer\LocalFileProvider.java src\com\example\storageanalyzer\MainActivity.java || exit /b 1

echo [4/7] d8
"%JDK%\bin\jar.exe" cf build\classes.jar -C build\classes .
"%JDK%\bin\java.exe" -cp toolbin\r8.jar com.android.tools.r8.D8 --lib toolbin\android.jar --min-api 26 --output build\dex build\classes.jar || exit /b 1

echo [5/7] package dex
copy /Y build\base.apk build\unsigned.apk >nul
"%JDK%\bin\jar.exe" uf build\unsigned.apk -C build\dex classes.dex

echo [6/7] compile signer
"%JDK%\bin\javac.exe" -cp toolbin\apksig.jar -d build\signer tools\SignApk.java || exit /b 1

echo [7/7] sign
"%JDK%\bin\java.exe" -cp "build\signer;toolbin\apksig.jar" SignApk build\unsigned.apk StorageAnalyzer.apk debug.jks android androiddebugkey || exit /b 1

echo.
echo DONE: %CD%\StorageAnalyzer.apk
