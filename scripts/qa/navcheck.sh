#!/bin/bash
# navcheck.sh : navigation round trips. For each link on Home: open it, then tap every tab and Back, and check
# the expected screen shows (by a marker text). Prints PASS/FAIL lines.
# Run before every APK, on the emulator with sample data loaded (Settings → Sample data).
A="$(cd "$(dirname "$0")/../.." && pwd)/.android-sdk/platform-tools/adb"
D="$(cd "$(dirname "$0")" && pwd)"
T="python3 $D/tapt.py"
dump() { $A exec-out uiautomator dump /dev/tty 2>/dev/null; }
has() { dump | grep -q "$1"; }
HOME_MARK="Edit home"
check() {
  sleep 2
  # Home keeps its scroll position: scroll to the top before looking for its header.
  # Home's marker is its "Edit home" button (the greeting changes with the time of day and can be hidden).
  # Home is long (Recent's "See all" is far down): flick up enough times to reach the top.
  [ "$2" = "$HOME_MARK" ] && { for i in 1 2 3 4 5 6 7 8; do $A shell input swipe 540 700 540 1900 150; done; sleep 1; }
  if has "$2"; then echo "PASS $1"; else echo "FAIL $1 (expected '$2')"; fi
}
home() { $A shell am force-stop app.khutru; $A shell am start -n app.khutru/.MainActivity >/dev/null; sleep 5; }
# find TEXT_PREFIX: scrolls Home down until a node starting with it is on screen; prints its full text
find() { for i in 0 1 2 3 4 5; do n=$(dump | grep -o "text=\"$1[^\"]*\"" | head -1 | sed 's/text="//;s/"$//'); [ -n "$n" ] && { echo "$n"; return; }; $A shell input swipe 540 1600 540 900 300; sleep 1; done; }
tabs() { # after following a link: every tab, then back to Home
  $T Activity >/dev/null; check "$1 -> Activity tab" "Search all entries"
  $T Reports >/dev/null; check "$1 -> Reports tab" "Period: "
  $T More >/dev/null; check "$1 -> More tab" "Search settings and tools"
  $T Home >/dev/null; check "$1 -> Home tab" "$HOME_MARK"
}
# Links that open another tab or screen from Home, by the text to tap.
for link in "Spent in" "Came in" "See all"; do
  home
  node=$(find "$link")
  [ -z "$node" ] && { echo "SKIP $link (not on screen)"; continue; }
  # Several widgets have "See all" (Budgets, Bills, Recent): Recent's, the last one, is the one that opens a tab.
  if [ "$link" = "See all" ]; then
    for i in 1 2 3 4 5 6; do $A shell input swipe 540 1600 540 900 300; done; sleep 1
    n=$(dump | grep -o 'text="See all"' | wc -l); $T "See all" $((n - 1)) >/dev/null
  else $T "$node" >/dev/null; fi
  sleep 2
  tabs "$link"
done
# A screen opened on top of Home must come back to Home with Back.
for link in "Groceries" "Cash"; do
  home; node=$(find "$link"); [ -z "$node" ] && { echo "SKIP $link"; continue; }
  $T "$node" >/dev/null || { echo "SKIP $link"; continue; }
  sleep 2; $A shell input keyevent 4; check "$link then Back" "$HOME_MARK"
done
# Each tab, then Back, ends on Home.
for t in Activity Reports More; do home; $T "$t" >/dev/null; sleep 2; $A shell input keyevent 4; check "$t then Back" "$HOME_MARK"; done
