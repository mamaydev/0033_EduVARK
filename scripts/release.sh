#!/usr/bin/env bash
#
# EduVARK Android release helper.
#
# Stages are deliberately separate so the same commands can later be moved to
# GitHub Actions without changing the release logic:
#
#   prepare  Build, sign, verify, checksum, and extract release notes.
#   draft    Create a GitHub Release draft from verified artifacts.
#   publish  Publish an existing draft (requires explicit confirmation).
#
# This script never pushes commits, never force-updates tags, never deletes
# releases, and never prints signing credentials.

set -euo pipefail

APP_NAME="EduVARK"
EXPECTED_APPLICATION_ID="com.mamay.eduvark"

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

GRADLE_FILE="$ROOT_DIR/app/build.gradle.kts"
CHANGELOG_FILE="$ROOT_DIR/CHANGELOG.md"
KEYSTORE_PROPS="$ROOT_DIR/keystore.properties"
DIST_DIR="$ROOT_DIR/dist"

die() {
  printf 'ERROR: %s\n' "$*" >&2
  exit 1
}

info() {
  printf '%s\n' "$*"
}

usage() {
  cat <<'EOF'
Usage: scripts/release.sh <command>

Commands:
  prepare   Build signed release APK, verify it, write SHA-256 and release notes.
  draft     Create a draft GitHub Release from dist/ (tag must already be pushed).
  publish   Publish an existing draft after interactive confirmation.
  help      Show this message.

Environment:
  JAVA_HOME         JDK 17+ used by Gradle. Defaults to Android Studio JBR.
  ANDROID_SDK_ROOT  Android SDK path. Defaults to ~/Library/Android/sdk.
  APKSIGNER         Override apksigner path.
  AAPT2             Override aapt2 path.
  ZIPALIGN          Override zipalign path.

Examples:
  ./scripts/release.sh prepare
  git tag -a v1.0.0 -m "EduVARK 1.0.0"
  git push origin v1.0.0
  ./scripts/release.sh draft
  ./scripts/release.sh publish
EOF
}

require_file() {
  [ -f "$1" ] || die "File tidak ditemukan: $1"
}

version_name() {
  sed -n 's/^[[:space:]]*versionName = "\(.*\)"/\1/p' "$GRADLE_FILE" | head -n 1
}

version_code() {
  sed -n 's/^[[:space:]]*versionCode = \([0-9][0-9]*\)/\1/p' "$GRADLE_FILE" | head -n 1
}

configure_toolchain() {
  if [ -z "${JAVA_HOME:-}" ]; then
    local jbr="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    if [ -x "$jbr/bin/java" ]; then
      JAVA_HOME="$jbr"
      export JAVA_HOME
    else
      die "JAVA_HOME belum diset dan Android Studio JBR tidak ditemukan."
    fi
  fi
  [ -x "$JAVA_HOME/bin/java" ] || die "JAVA_HOME tidak valid: $JAVA_HOME"
  # apksigner is a shell wrapper that resolves `java` from PATH on some SDK
  # versions; keep the selected JDK first so verification never falls back to
  # a missing system Java.
  export PATH="$JAVA_HOME/bin:$PATH"

  local sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
  if [ -z "$sdk" ] && [ -f "$ROOT_DIR/local.properties" ]; then
    sdk="$(sed -n 's/^sdk\.dir=//p' "$ROOT_DIR/local.properties" | head -n 1)"
  fi
  if [ -z "$sdk" ]; then
    sdk="$HOME/Library/Android/sdk"
  fi
  [ -d "$sdk" ] || die "Android SDK tidak ditemukan: $sdk"

  local build_tools build_tools_name
  build_tools_name="$(find "$sdk/build-tools" -maxdepth 1 -mindepth 1 -type d -exec basename {} \; 2>/dev/null \
    | sort -t. -k1,1n -k2,2n -k3,3n | tail -n 1)"
  [ -n "$build_tools_name" ] || die "build-tools Android tidak ditemukan di $sdk/build-tools"
  build_tools="$sdk/build-tools/$build_tools_name"

  APKSIGNER="${APKSIGNER:-$build_tools/apksigner}"
  AAPT2="${AAPT2:-$build_tools/aapt2}"
  ZIPALIGN="${ZIPALIGN:-$build_tools/zipalign}"
  export APKSIGNER AAPT2 ZIPALIGN

  [ -x "$APKSIGNER" ] || die "apksigner tidak ditemukan: $APKSIGNER"
  [ -x "$AAPT2" ] || die "aapt2 tidak ditemukan: $AAPT2"
  [ -x "$ZIPALIGN" ] || die "zipalign tidak ditemukan: $ZIPALIGN"
}

release_paths() {
  VERSION_NAME="$(version_name)"
  VERSION_CODE="$(version_code)"
  [ -n "$VERSION_NAME" ] || die "versionName tidak ditemukan di $GRADLE_FILE"
  [ -n "$VERSION_CODE" ] || die "versionCode tidak ditemukan di $GRADLE_FILE"

  local major minor patch extra expected_code part
  IFS='.' read -r major minor patch extra <<< "$VERSION_NAME"
  [ -n "$major" ] && [ -n "$minor" ] && [ -n "$patch" ] && [ -z "${extra:-}" ] \
    || die "versionName harus SemVer tiga bagian: $VERSION_NAME"
  for part in "$major" "$minor" "$patch"; do
    case "$part" in
      ''|*[!0-9]*) die "versionName harus SemVer numerik: $VERSION_NAME" ;;
    esac
  done
  expected_code=$((major * 10000 + minor * 100 + patch))
  [ "$VERSION_CODE" = "$expected_code" ] \
    || die "versionCode $VERSION_CODE tidak sesuai formula untuk $VERSION_NAME (harus $expected_code)."

  TAG="v$VERSION_NAME"
  APK_NAME="${APP_NAME}-${VERSION_NAME}.apk"
  APK_PATH="$DIST_DIR/$APK_NAME"
  SHA_PATH="$DIST_DIR/$APK_NAME.sha256"
  NOTES_PATH="$DIST_DIR/RELEASE_NOTES-${VERSION_NAME}.md"
}

sha256_file() {
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$1" | awk '{print $1}'
  elif command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | awk '{print $1}'
  else
    die "shasum/sha256sum tidak tersedia."
  fi
}

verify_checksum() {
  require_file "$APK_PATH"
  require_file "$SHA_PATH"
  local expected actual
  expected="$(awk '{print $1}' "$SHA_PATH")"
  actual="$(sha256_file "$APK_PATH")"
  [ "$expected" = "$actual" ] || die "Checksum tidak cocok untuk $APK_PATH"
}

verify_clean_tree() {
  if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
    die "Working tree memiliki perubahan tracked. Commit dulu sebelum draft/publish."
  fi
}

verify_frontend_repo() {
  local url
  url="$(git remote get-url origin 2>/dev/null || true)"
  case "$url" in
    *0033_EduVARK*) : ;;
    *) die "Script harus dijalankan di repo frontend 0033_EduVARK (origin: ${url:-tidak ada})." ;;
  esac
}

verify_artifact() {
  local badging
  badging="$("$AAPT2" dump badging "$APK_PATH" 2>/dev/null)"
  badging="${badging%%$'\n'*}"
  [ -n "$badging" ] || die "Tidak dapat membaca metadata APK: $APK_PATH"

  case "$badging" in
    *"name='$EXPECTED_APPLICATION_ID'"*) : ;;
    *) die "applicationId APK bukan $EXPECTED_APPLICATION_ID: $badging" ;;
  esac
  case "$badging" in
    *"versionCode='$VERSION_CODE'"*) : ;;
    *) die "versionCode APK bukan $VERSION_CODE: $badging" ;;
  esac
  case "$badging" in
    *"versionName='$VERSION_NAME'"*) : ;;
    *) die "versionName APK bukan $VERSION_NAME: $badging" ;;
  esac

  "$APKSIGNER" verify --verbose --print-certs "$APK_PATH" >/dev/null \
    || die "APK gagal diverifikasi oleh apksigner."
  "$ZIPALIGN" -c -v 4 "$APK_PATH" >/dev/null \
    || die "APK gagal verifikasi zipalign."
}

extract_notes() {
  require_file "$CHANGELOG_FILE"
  mkdir -p "$DIST_DIR"

  awk -v version="$VERSION_NAME" '
    $0 ~ "^## \\[" version "\\]" { found = 1; next }
    found && /^## \[/ { exit }
    found { print }
  ' "$CHANGELOG_FILE" > "$DIST_DIR/.notes-body.md"

  if [ ! -s "$DIST_DIR/.notes-body.md" ]; then
    die "Section [$VERSION_NAME] tidak ditemukan di CHANGELOG.md."
  fi

  local sha
  sha="$(sha256_file "$APK_PATH")"
  {
    printf '# %s %s\n\n' "$APP_NAME" "$VERSION_NAME"
    printf -- '- Tag: `%s`\n' "$TAG"
    printf -- '- APK: `%s`\n' "$APK_NAME"
    printf -- '- SHA-256: `%s`\n' "$sha"
    printf -- '- Persyaratan: Android 7.0+ (minSdk 24)\n\n'
    cat "$DIST_DIR/.notes-body.md"
  } > "$NOTES_PATH"
  rm -f "$DIST_DIR/.notes-body.md"
}

cmd_prepare() {
  configure_toolchain
  release_paths
  verify_frontend_repo

  require_file "$KEYSTORE_PROPS"
  require_file "$CHANGELOG_FILE"

  info "== EduVARK $VERSION_NAME ($VERSION_CODE) =="
  info "APK target: $APK_NAME"
  info "Keystore : $KEYSTORE_PROPS (tidak dibaca/dicetak oleh script)"
  info ""

  if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
    info "PERINGATAN: working tree memiliki perubahan tracked; prepare tetap dijalankan."
    info ""
  fi

  info "== Build dan test =="
  ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease

  local built="$ROOT_DIR/app/build/outputs/apk/release/app-release.apk"
  [ -f "$built" ] || die "APK release tidak ditemukan: $built (pastikan signing config valid)."
  case "$built" in
    *unsigned*) die "APK release unsigned; signing config tidak aktif." ;;
  esac

  mkdir -p "$DIST_DIR"
  cp -f "$built" "$APK_PATH"
  verify_artifact

  if command -v shasum >/dev/null 2>&1; then
    (cd "$DIST_DIR" && shasum -a 256 "$APK_NAME" > "$APK_NAME.sha256")
  else
    (cd "$DIST_DIR" && sha256sum "$APK_NAME" > "$APK_NAME.sha256")
  fi
  verify_checksum
  extract_notes

  local size sha
  size="$(wc -c < "$APK_PATH" | tr -d ' ')"
  sha="$(sha256_file "$APK_PATH")"
  info ""
  info "== Siap =="
  info "APK      : $APK_PATH"
  info "Ukuran   : $size byte"
  info "SHA-256  : $sha"
  info "Checksum : $SHA_PATH"
  info "Notes    : $NOTES_PATH"
  info ""
  info "Langkah berikutnya (butuh persetujuan Owner):"
  info "  git tag -a $TAG -m \"$APP_NAME $VERSION_NAME\""
  info "  git push origin $TAG"
  info "  ./scripts/release.sh draft"
  info "  ./scripts/release.sh publish"
}

cmd_draft() {
  configure_toolchain
  release_paths
  verify_frontend_repo
  verify_clean_tree
  require_file "$APK_PATH"
  require_file "$SHA_PATH"
  require_file "$NOTES_PATH"
  verify_checksum
  verify_artifact

  command -v gh >/dev/null 2>&1 || die "GitHub CLI (gh) tidak tersedia."
  gh auth status >/dev/null 2>&1 || die "GitHub CLI belum login."

  local head tag_commit remote_tag
  head="$(git rev-parse HEAD)"
  tag_commit="$(git rev-parse "$TAG^{commit}" 2>/dev/null || true)"
  [ -n "$tag_commit" ] || die "Tag lokal $TAG belum ada."
  [ "$tag_commit" = "$head" ] || die "Tag $TAG tidak menunjuk HEAD."

  # ls-remote returns the tag object SHA for annotated tags; resolve the
  # peeled commit so the check compares commit to commit. Fall back to the
  # tag ref for lightweight tags.
  remote_tag="$(git ls-remote origin "refs/tags/$TAG^{}" | awk 'NR == 1 {print $1}')"
  if [ -z "$remote_tag" ]; then
    remote_tag="$(git ls-remote --tags origin "refs/tags/$TAG" | awk 'NR == 1 {print $1}')"
  fi
  [ -n "$remote_tag" ] || die "Tag $TAG belum di-push ke origin. Jalankan: git push origin $TAG"
  [ "$remote_tag" = "$head" ] || die "Tag remote $TAG tidak menunjuk HEAD."

  if gh release view "$TAG" >/dev/null 2>&1; then
    die "Release $TAG sudah ada. Script tidak menimpa release."
  fi

  gh release create "$TAG" \
    --draft \
    --title "$APP_NAME $VERSION_NAME" \
    --notes-file "$NOTES_PATH" \
    "$APK_PATH" \
    "$SHA_PATH"

  info "Draft release $TAG dibuat. Verifikasi aset sebelum publish:"
  info "  gh release view $TAG"
  info "  ./scripts/release.sh publish"
}

cmd_publish() {
  configure_toolchain
  release_paths
  verify_frontend_repo
  verify_clean_tree
  require_file "$APK_PATH"
  require_file "$SHA_PATH"
  require_file "$NOTES_PATH"
  verify_checksum
  verify_artifact

  command -v gh >/dev/null 2>&1 || die "GitHub CLI (gh) tidak tersedia."
  gh auth status >/dev/null 2>&1 || die "GitHub CLI belum login."

  local is_draft
  is_draft="$(gh release view "$TAG" --json isDraft --jq '.isDraft' 2>/dev/null || true)"
  [ "$is_draft" = "true" ] || die "Draft release $TAG tidak ditemukan atau sudah dipublikasikan."

  info "Release yang akan dipublikasikan:"
  info "  Tag    : $TAG"
  info "  Judul  : $APP_NAME $VERSION_NAME"
  info "  APK    : $APK_NAME"
  info "  SHA256 : $(sha256_file "$APK_PATH")"
  info ""
  printf 'Ketik %s untuk melanjutkan publish: ' "$TAG"
  read -r confirm
  [ "$confirm" = "$TAG" ] || die "Publish dibatalkan."

  gh release edit "$TAG" --draft=false --latest
  info ""
  info "Release $TAG dipublikasikan."
  gh release view "$TAG"
}

case "${1:-help}" in
  prepare) cmd_prepare ;;
  draft) cmd_draft ;;
  publish) cmd_publish ;;
  help|-h|--help) usage ;;
  *) usage; die "Command tidak dikenal: ${1:-}" ;;
esac
