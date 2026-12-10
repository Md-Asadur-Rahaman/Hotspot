#!/usr/bin/env sh
# Lightweight Gradle 8.11.1 launcher. Uses an installed Gradle when available;
# otherwise downloads the pinned distribution into the user's Gradle cache.
set -eu
VERSION="8.11.1"
if command -v gradle >/dev/null 2>&1; then
  INSTALLED="$(gradle --version 2>/dev/null | sed -n 's/^Gradle \([0-9][^ ]*\)$/\1/p' | head -n 1)"
  if [ "$INSTALLED" = "$VERSION" ]; then exec gradle "$@"; fi
fi
BASE="${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/hotspot-gradle-$VERSION"
DIST="$BASE/gradle-$VERSION"
if [ ! -x "$DIST/bin/gradle" ]; then
  mkdir -p "$BASE"
  ZIP="$BASE/gradle-$VERSION-bin.zip"
  if ! command -v curl >/dev/null 2>&1; then echo "curl is required to download Gradle $VERSION" >&2; exit 1; fi
  curl -fL --retry 3 "https://services.gradle.org/distributions/gradle-$VERSION-bin.zip" -o "$ZIP"
  if ! command -v unzip >/dev/null 2>&1; then echo "unzip is required to install Gradle $VERSION" >&2; exit 1; fi
  unzip -q -o "$ZIP" -d "$BASE"
  rm -f "$ZIP"
fi
exec "$DIST/bin/gradle" "$@"
