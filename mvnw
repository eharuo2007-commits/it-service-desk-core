#!/bin/sh
# Apache Maven Wrapper (only-script mode)
set -e

MAVEN_VERSION="3.9.9"
DIST_URL="https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/${MAVEN_VERSION}/apache-maven-${MAVEN_VERSION}-bin.tar.gz"
WRAPPER_BASE="${HOME}/.m2/wrapper/dists/apache-maven-${MAVEN_VERSION}"
MVN_BIN="${WRAPPER_BASE}/apache-maven-${MAVEN_VERSION}/bin/mvn"

if command -v mvn >/dev/null 2>&1; then
  exec mvn "$@"
fi

if [ ! -x "$MVN_BIN" ]; then
  mkdir -p "$WRAPPER_BASE"
  TMP_ARCHIVE="${WRAPPER_BASE}/maven.tar.gz"
  if command -v curl >/dev/null 2>&1; then
    curl -fsSL "$DIST_URL" -o "$TMP_ARCHIVE"
  elif command -v wget >/dev/null 2>&1; then
    wget -qO "$TMP_ARCHIVE" "$DIST_URL"
  else
    echo "Erro: curl ou wget necessario para baixar Apache Maven ${MAVEN_VERSION}." >&2
    exit 1
  fi
  tar -xzf "$TMP_ARCHIVE" -C "$WRAPPER_BASE"
  rm -f "$TMP_ARCHIVE"
fi

exec "$MVN_BIN" "$@"
