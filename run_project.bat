@echo off
echo 1. Stopping project and removing ghost containers...
docker-compose down --remove-orphans --volumes

echo.
echo 2. Waiting 2 seconds for Windows to release the ports...
timeout /t 2 /nobreak

echo.
echo 3. Starting the HPC Security Project...
docker-compose up --build
pause