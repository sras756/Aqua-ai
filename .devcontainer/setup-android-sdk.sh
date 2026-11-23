#!/usr/bin/env bash
set -euo pipefail

SDK_DIR="${ANDROID_HOME:-/opt/android-sdk}"
if [ ! -w "$(dirname "$SDK_DIR")" ] && command -v sudo >/dev/null 2>&1; then
  sudo mkdir -p "$SDK_DIR"
  sudo chown -R "$(id -u):$(id -g)" "$SDK_DIR"
else
  mkdir -p "$SDK_DIR" 2>/dev/null || {
    SDK_DIR="$HOME/android-sdk"
    mkdir -p "$SDK_DIR"
  }
fi

CMDLINE_DIR="$SDK_DIR/cmdline-tools"
SDKMANAGER="$CMDLINE_DIR/latest/bin/sdkmanager"

if [ ! -x "$SDKMANAGER" ]; then
  echo "Installing Android SDK command-line tools into $SDK_DIR..."
  PKG_NAME="$(curl -fsSL https://dl.google.com/android/repository/repository2-1.xml \
    | grep -oE 'commandlinetools-linux-[0-9]+_latest\.zip' \
    | tail -n 1 || true)"
  if [ -z "$PKG_NAME" ]; then
    PKG_NAME="commandlinetools-linux-11076708_latest.zip"
  fi

  TMP_DIR="$(mktemp -d)"
  trap 'rm -rf "$TMP_DIR"' EXIT
  curl -fsSL "https://dl.google.com/android/repository/${PKG_NAME}" -o "$TMP_DIR/cmdline-tools.zip"
  unzip -q "$TMP_DIR/cmdline-tools.zip" -d "$TMP_DIR/unpacked"

  rm -rf "$CMDLINE_DIR/latest"
  mkdir -p "$CMDLINE_DIR/latest"
  if [ -d "$TMP_DIR/unpacked/cmdline-tools" ]; then
    mv "$TMP_DIR/unpacked/cmdline-tools/"* "$CMDLINE_DIR/latest/"
  elif [ -d "$TMP_DIR/unpacked/tools" ]; then
    mv "$TMP_DIR/unpacked/tools/"* "$CMDLINE_DIR/latest/"
  else
    mv "$TMP_DIR/unpacked/"* "$CMDLINE_DIR/latest/"
  fi
fi

export ANDROID_HOME="$SDK_DIR"
export ANDROID_SDK_ROOT="$SDK_DIR"
export PATH="$SDK_DIR/cmdline-tools/latest/bin:$SDK_DIR/platform-tools:$PATH"

for RC_FILE in "$HOME/.bashrc" "$HOME/.profile"; do
  if [ -f "$RC_FILE" ] || [ "$RC_FILE" = "$HOME/.bashrc" ]; then
    touch "$RC_FILE"
    if ! grep -q "ANDROID_HOME=" "$RC_FILE"; then
      {
        echo ""
        echo "export ANDROID_HOME=\"$SDK_DIR\""
        echo "export ANDROID_SDK_ROOT=\"$SDK_DIR\""
        echo "export PATH=\"\$ANDROID_HOME/cmdline-tools/latest/bin:\$ANDROID_HOME/platform-tools:\$PATH\""
      } >> "$RC_FILE"
    fi
  fi
done

echo "Accepting Android SDK licenses..."
set +o pipefail
yes | "$SDKMANAGER" --sdk_root="$SDK_DIR" --licenses >/dev/null
set -o pipefail

echo "Installing Android SDK packages (API 36, build-tools 36.0.0, platform-tools)..."
"$SDKMANAGER" --sdk_root="$SDK_DIR" \
  "platform-tools" \
  "platforms;android-36" \
  "build-tools;36.0.0"

# Install Android 36.1 platform package if published for compileSdk minorApiLevel 1
"$SDKMANAGER" --sdk_root="$SDK_DIR" "platforms;android-36.1" >/dev/null 2>&1 || true

# Ensure local .env and debug.keystore exist for Gradle builds
if [ ! -f .env ] && [ -f .env.example ]; then
  cp .env.example .env
fi

if [ ! -f debug.keystore ]; then
  if [ -f debug.keystore.base64 ]; then
    base64 --decode debug.keystore.base64 > debug.keystore
  elif command -v keytool >/dev/null 2>&1; then
    keytool -genkeypair -v -keystore debug.keystore \
      -storepass android -alias androiddebugkey -keypass android \
      -keyalg RSA -keysize 2048 -validity 10000 \
      -dname "CN=Android Debug,O=Android,C=US"
  fi
fi

echo "Android SDK ready at: $SDK_DIR"
echo "Run builds with: ANDROID_HOME=\"$SDK_DIR\" ANDROID_SDK_ROOT=\"$SDK_DIR\" gradle :app:lintDebug :app:assembleDebug --no-daemon"
