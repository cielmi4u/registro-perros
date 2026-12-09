@echo off
rem Levanta todo: crea .env si falta y arranca los contenedores.
if not exist .env copy .env.example .env
docker compose up --build
