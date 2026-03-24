@echo off
setlocal

echo ============================================
echo  Nine Whisper - Setup
echo ============================================
echo.

REM Check for git
where git >nul 2>&1
if %errorlevel% neq 0 (
    echo ERROR: git not found. Install Git for Windows.
    pause
    exit /b 1
)

REM Check for cmake
where cmake >nul 2>&1
if %errorlevel% neq 0 (
    echo ERROR: cmake not found.
    echo Install from: https://cmake.org/download/
    echo Or: winget install Kitware.CMake
    pause
    exit /b 1
)

echo [1/4] Cloning whisper.cpp...
if not exist whisper.cpp (
    git clone --depth 1 https://github.com/ggml-org/whisper.cpp.git
) else (
    echo Already cloned, skipping.
)

echo.
echo [2/4] Building whisper-stream...
cd whisper.cpp
cmake -B build -DWHISPER_SDL2=ON
if %errorlevel% neq 0 (
    echo.
    echo CMake configure failed.
    echo.
    echo You need SDL2 development libraries. Options:
    echo   1. Install vcpkg, then: vcpkg install sdl2:x64-windows
    echo      Then re-run with: cmake -B build -DWHISPER_SDL2=ON -DCMAKE_TOOLCHAIN_FILE=[vcpkg-root]/scripts/buildsystems/vcpkg.cmake
    echo   2. Download SDL2 dev libs from https://github.com/libsdl-org/SDL/releases
    echo      Extract and set SDL2_DIR environment variable.
    echo.
    echo Also make sure you have Visual Studio Build Tools installed:
    echo   winget install Microsoft.VisualStudio.2022.BuildTools
    pause
    exit /b 1
)

cmake --build build --config Release -j
if %errorlevel% neq 0 (
    echo Build failed.
    pause
    exit /b 1
)

cd ..

echo.
echo [3/4] Copying whisper-stream.exe...
copy /Y whisper.cpp\build\bin\Release\whisper-stream.exe . >nul 2>&1
if not exist whisper-stream.exe (
    copy /Y whisper.cpp\build\bin\whisper-stream.exe . >nul 2>&1
)
if not exist whisper-stream.exe (
    echo WARNING: Could not find whisper-stream.exe in build output.
    echo Check whisper.cpp\build\bin\ manually.
    dir /s /b whisper.cpp\build\*.exe 2>nul
)

echo.
echo [4/4] Downloading model...
if not exist ggml-base.bin (
    echo Downloading ggml-base.bin (142 MB)...
    curl -L -o ggml-base.bin https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.bin
    if %errorlevel% neq 0 (
        echo Download failed. Download manually from:
        echo https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.bin
    )
) else (
    echo Model already exists, skipping.
)

echo.
echo ============================================
echo  Setup complete!
echo  Run: run.bat
echo ============================================
pause
