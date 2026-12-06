#!/usr/bin/env bash
# Remove preinstalled apps that a robot phone does not need.
#
# Uses "pm uninstall -k --user 0": the app disappears for the user,
# but stays in the system partition, so it can always be restored:
#   ./debloat.sh restore
#
# Tested on: Huawei Y5 2018 (DRA-L21), Android 8.1.
# Other phones: check the list first, package names differ.
#
# Usage:
#   ./debloat.sh            # backup package list, then remove (asks to confirm)
#   ./debloat.sh -y         # same, no question
#   ./debloat.sh restore    # put every app from the list back
set -euo pipefail

DIR="$(cd "$(dirname "$0")" && pwd)"
LIST="$DIR/debloat-list.txt"

command -v adb >/dev/null || { echo "adb not found. Install android-tools."; exit 1; }
adb get-state >/dev/null 2>&1 || { echo "No phone. Connect it and allow USB debugging."; exit 1; }

# Package names only: skip comments and empty lines.
packages() { grep -v '^\s*#' "$LIST" | awk 'NF {print $1}'; }

if [[ "${1:-}" == "restore" ]]; then
  for p in $(packages); do
    printf '%-55s ' "$p"
    adb shell cmd package install-existing "$p" 2>&1 | tr -d '\r' | tail -1
  done
  exit 0
fi

backup="$DIR/backup-packages-$(date +%Y%m%d-%H%M%S).txt"
adb shell pm list packages -f | tr -d '\r' > "$backup"
echo "Backup of installed packages: $backup"

echo "Will remove $(packages | wc -l) apps (restorable with: $0 restore)."
if [[ "${1:-}" != "-y" ]]; then
  read -r -p "Continue? [y/N] " ok
  [[ "$ok" == "y" || "$ok" == "Y" ]] || exit 0
fi

for p in $(packages); do
  printf '%-55s ' "$p"
  adb shell pm uninstall -k --user 0 "$p" 2>&1 | tr -d '\r' | tail -1
done
