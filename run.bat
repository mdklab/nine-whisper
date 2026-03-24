@echo off
echo Compiling NineWhisper...
javac NineWhisper.java
if %errorlevel% neq 0 (
    echo.
    echo Compilation failed. Make sure Java JDK is installed.
    echo Download from: https://adoptium.net/
    pause
    exit /b 1
)
echo Starting Nine Whisper...
java NineWhisper
