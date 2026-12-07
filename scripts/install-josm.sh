#!/usr/bin/env bash
set -euo pipefail

JOSM_URL="${JOSM_JAR_URL:-https://josm.openstreetmap.de/download/josm-tested.jar}"
JOSM_VERSION="${JOSM_VERSION:-1.5-SNAPSHOT}"
CACHE_DIR="${XDG_CACHE_HOME:-${HOME}/.cache}/josm-maven"
JAR_PATH="${CACHE_DIR}/josm-tested.jar"

mkdir -p "${CACHE_DIR}"
if [[ ! -f "${JAR_PATH}" ]]; then
  echo "Downloading ${JOSM_URL}..."
  curl -fsSL -o "${JAR_PATH}" "${JOSM_URL}"
fi

mvn -B install:install-file \
  -Dfile="${JAR_PATH}" \
  -DgroupId=org.openstreetmap.josm \
  -DartifactId=josm \
  -Dversion="${JOSM_VERSION}" \
  -Dpackaging=jar
