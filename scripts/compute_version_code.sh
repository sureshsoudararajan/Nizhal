#!/usr/bin/env bash
set -euo pipefail

# Compute non-colliding Android versionCode from semver tag:
#   versionCode = MAJOR * 1_000_000 + MINOR * 10_000 + PATCH * 100 + PRERELEASE_SLOT
# Guarantees:
#   - MINOR and PATCH bounded to 0..99 (overflow into adjacent fields rejected)
#   - Pre-release slots 0..98 < stable release slot 99
#   - alpha(1..19) < beta(20..49) < rc(50..89) < final(99)

TAG="${1:-}"
if [[ ! "$TAG" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)(-[0-9A-Za-z.]+)?$ ]]; then
  echo "ERROR: Invalid release tag '$TAG'. Expected vMAJOR.MINOR.PATCH[-prerelease]" >&2
  exit 1
fi

MAJOR=$((10#${BASH_REMATCH[1]}))
MINOR=$((10#${BASH_REMATCH[2]}))
PATCH=$((10#${BASH_REMATCH[3]}))
PRERELEASE="${BASH_REMATCH[4]:-}"

if [ "$MAJOR" -gt 2000 ] || [ "$MINOR" -ge 100 ] || [ "$PATCH" -ge 100 ]; then
  echo "ERROR: Version component out of safe Android versionCode bounds: $TAG" >&2
  exit 1
fi

SLOT=99
if [ -n "$PRERELEASE" ]; then
  LOWER_PRE="${PRERELEASE#-}"
  LOWER_PRE="$(printf '%s' "$LOWER_PRE" | tr '[:upper:]' '[:lower:]')"
  case "$LOWER_PRE" in
    alpha*)
      NUM="${LOWER_PRE#alpha}"
      NUM="${NUM//[^0-9]/}"
      NUM=$((10#${NUM:-1}))
      [ "$NUM" -lt 1 ] && NUM=1
      [ "$NUM" -gt 19 ] && NUM=19
      SLOT=$NUM
      ;;
    beta*)
      NUM="${LOWER_PRE#beta}"
      NUM="${NUM//[^0-9]/}"
      NUM=$((10#${NUM:-0}))
      [ "$NUM" -gt 29 ] && NUM=29
      SLOT=$((20 + NUM))
      ;;
    rc*)
      NUM="${LOWER_PRE#rc}"
      NUM="${NUM//[^0-9]/}"
      NUM=$((10#${NUM:-0}))
      [ "$NUM" -gt 39 ] && NUM=39
      SLOT=$((50 + NUM))
      ;;
    *)
      NUM="${LOWER_PRE//[^0-9]/}"
      NUM=$((10#${NUM:-0}))
      [ "$NUM" -gt 8 ] && NUM=8
      SLOT=$((90 + NUM))
      ;;
  esac
fi

VC=$((MAJOR * 1000000 + MINOR * 10000 + PATCH * 100 + SLOT))
if [ "$VC" -lt 1 ]; then VC=1; fi
echo "$VC"
