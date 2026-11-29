#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COMPUTE="$SCRIPT_DIR/compute_version_code.sh"

assert_eq() {
  local expected="$1"
  local actual="$2"
  local label="$3"
  if [ "$expected" != "$actual" ]; then
    echo "FAIL [$label]: expected '$expected', got '$actual'" >&2
    exit 1
  fi
}

assert_fails() {
  local tag="$1"
  if "$COMPUTE" "$tag" >/dev/null 2>&1; then
    echo "FAIL: expected failure for invalid tag '$tag'" >&2
    exit 1
  fi
}

assert_eq "1000099" "$("$COMPUTE" "v1.0.0")" "v1.0.0"
assert_eq "1000101" "$("$COMPUTE" "v1.0.1-alpha1")" "v1.0.1-alpha1"
assert_eq "1000121" "$("$COMPUTE" "v1.0.1-beta1")" "v1.0.1-beta1"
assert_eq "1000151" "$("$COMPUTE" "v1.0.1-rc1")" "v1.0.1-rc1"
assert_eq "1000152" "$("$COMPUTE" "v1.0.1-rc2")" "v1.0.1-rc2"
assert_eq "1000199" "$("$COMPUTE" "v1.0.1")" "v1.0.1"
assert_eq "1000299" "$("$COMPUTE" "v1.0.2")" "v1.0.2"
assert_eq "1020099" "$("$COMPUTE" "v1.2.0")" "v1.2.0"
assert_eq "1999999" "$("$COMPUTE" "v1.99.99")" "v1.99.99"

# Strict monotonicity across prerelease -> final -> next patch -> next minor
A1="$("$COMPUTE" "v1.0.1-alpha1")"
B1="$("$COMPUTE" "v1.0.1-beta1")"
R1="$("$COMPUTE" "v1.0.1-rc1")"
R2="$("$COMPUTE" "v1.0.1-rc2")"
F1="$("$COMPUTE" "v1.0.1")"
F2="$("$COMPUTE" "v1.0.2")"
M2="$("$COMPUTE" "v1.1.0")"
[ "$A1" -lt "$B1" ] && [ "$B1" -lt "$R1" ] && [ "$R1" -lt "$R2" ] && [ "$R2" -lt "$F1" ] && [ "$F1" -lt "$F2" ] && [ "$F2" -lt "$M2" ]

# Reject overflow and shell injection attempts
assert_fails "v1.100.0"
assert_fails "v1.0.100"
assert_fails "1.0.0"
assert_fails 'v1.0.0$(id)'
assert_fails 'v1.0.0`id`'
assert_fails "v1.0.0;echo_pwn"

echo "PASS: versionCode calculation tests passed."
