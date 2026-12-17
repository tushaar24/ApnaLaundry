#!/bin/sh
# Xcode Cloud: runs after the repo is cloned, before every action (build / test / archive).
# The Kotlin side (kmp/shared → Shared.framework) is built by Gradle from the Xcode build phase
# "Compile Kotlin Framework", and Xcode Cloud's macOS image has no Java. So install a JDK here.
# The build phase picks it up from the Homebrew prefix (see project.pbxproj).
set -eu

if /usr/libexec/java_home >/dev/null 2>&1; then
  echo "A JDK is already installed: $(/usr/libexec/java_home)"
elif ! command -v brew >/dev/null; then
  echo "No JDK and no Homebrew: cannot build the Kotlin framework." >&2
  exit 1
elif [ ! -x "$(brew --prefix)/opt/openjdk@21/bin/java" ]; then
  echo "Installing JDK 21 (Homebrew openjdk@21)…"
  HOMEBREW_NO_AUTO_UPDATE=1 HOMEBREW_NO_INSTALL_CLEANUP=1 brew install openjdk@21
  "$(brew --prefix)/opt/openjdk@21/bin/java" -version
fi

# Xcode Cloud routes traffic through an HTTP proxy given in HTTPS_PROXY. Gradle (the JVM) ignores
# that variable, so hand it over as Gradle system properties for the Maven / Kotlin downloads.
mkdir -p "$HOME/.gradle"
props="$HOME/.gradle/gradle.properties"
: > "$props"
proxy="${HTTPS_PROXY:-${https_proxy:-}}"
if [ -n "$proxy" ]; then
  hostport="${proxy#*://}"; hostport="${hostport%%/*}"; hostport="${hostport##*@}"
  host="${hostport%%:*}"; port="${hostport##*:}"
  [ "$port" = "$hostport" ] && port=80
  for scheme in http https; do
    echo "systemProp.$scheme.proxyHost=$host" >> "$props"
    echo "systemProp.$scheme.proxyPort=$port" >> "$props"
  done
  echo "Gradle will use the build proxy $host:$port"
fi
# Kotlin/Native + Gradle daemons need room; Xcode Cloud machines have plenty.
echo "org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8" >> "$props"
