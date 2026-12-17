#!/bin/sh
# Xcode Cloud: runs after the repo is cloned, before every action (build / test / archive).
# The Kotlin side (kmp/shared → Shared.framework) is built by Gradle from the Xcode build phase
# "Compile Kotlin Framework", and Xcode Cloud's macOS image has no Java. So fetch a JDK here
# (Eclipse Temurin 21 from Adoptium, no Homebrew) into ~/.mylaundry-jdk. The build phase looks
# there (see project.pbxproj). Commands are echoed (set -x) so a failure shows up in the log.
set -eux

JDK_DIR="$HOME/.mylaundry-jdk"

if [ -x "$JDK_DIR/Contents/Home/bin/java" ]; then
  echo "JDK already present"
else
  case "$(uname -m)" in
    arm64) arch=aarch64 ;;
    *) arch=x64 ;;
  esac
  tmp="$(mktemp -d)"
  curl -fsSL --retry 3 -o "$tmp/jdk.tar.gz" \
    "https://api.adoptium.net/v3/binary/latest/21/ga/mac/$arch/jdk/hotspot/normal/eclipse"
  tar -xzf "$tmp/jdk.tar.gz" -C "$tmp"
  home="$(find "$tmp" -maxdepth 3 -type d -path '*/Contents/Home' | head -n 1)"
  [ -n "$home" ]
  rm -rf "$JDK_DIR"
  mv "${home%/Contents/Home}" "$JDK_DIR"
  rm -rf "$tmp"
fi
"$JDK_DIR/Contents/Home/bin/java" -version

# Xcode Cloud routes traffic through an HTTP proxy given in HTTPS_PROXY. Gradle (the JVM) ignores
# that variable, so hand it over as Gradle system properties for the Maven / Kotlin downloads.
mkdir -p "$HOME/.gradle"
props="$HOME/.gradle/gradle.properties"
echo "org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8" > "$props"
proxy="${HTTPS_PROXY:-${https_proxy:-}}"
if [ -n "$proxy" ]; then
  hostport="${proxy#*://}"; hostport="${hostport%%/*}"; hostport="${hostport##*@}"
  host="${hostport%%:*}"; port="${hostport##*:}"
  if [ "$port" = "$hostport" ]; then port=80; fi
  for scheme in http https; do
    echo "systemProp.$scheme.proxyHost=$host" >> "$props"
    echo "systemProp.$scheme.proxyPort=$port" >> "$props"
  done
fi
cat "$props"
