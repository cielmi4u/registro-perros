#!/bin/sh
# Levanta todo: crea .env si falta y arranca los contenedores.
[ -f .env ] || cp .env.example .env
docker compose up --build
