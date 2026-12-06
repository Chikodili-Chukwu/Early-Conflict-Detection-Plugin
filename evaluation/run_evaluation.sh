#!/bin/bash
# Prototype evaluation for the Early Conflict Detection plugin.
# 1) Accuracy: 14 two-developer scenarios; the plugin predicts, then git really merges.
# 2) Check cost: time of one full check on a 40-file, 12,000-line repository.
# 3) Push-to-detection time: 15 random pushes with the plugin's real 2 s / 10 s timing (~3 min).
# Needs: git, Java 17+, perl. Run from this folder:  ./run_evaluation.sh
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/../FileOne/src/main/java/com/chikodili/earlyconflictdetection"
OUT="$(mktemp -d)"
javac -d "$OUT" "$SRC/RemoteChangeRetriever.java" "$SRC/ConflictAnalyzer.java" "$HERE"/src/*.java
export GIT_CONFIG_GLOBAL=/dev/null
J="java -cp $OUT com.chikodili.earlyconflictdetection"

L() { perl -i -pe "s/.*/$2/ if \$. == $1" "${3:-App.java}"; }
DEL() { perl -i -ne "print unless \$. == $1" App.java; }
INS() { perl -i -pe "\$_ .= \"newA\n\" if \$. == $1" App.java; }

scenario() {
  local name="$1" acmd="$2" bcmd="$3" d pred actual
  d=$(mktemp -d); cd "$d"
  git init -q --bare remote.git; git -C remote.git symbolic-ref HEAD refs/heads/main
  git clone -q remote.git A 2>/dev/null; cd A; git config user.name A; git config user.email a@x; git checkout -q -b main
  seq 1 25 | sed 's/^/line /' > App.java; seq 1 25 | sed 's/^/line /' > "My Notes.txt"; echo x > Other.java
  git add .; git commit -qm start; git push -q origin main 2>/dev/null; cd ..
  git clone -q remote.git B; git -C B config user.name B; git -C B config user.email b@x
  (cd A && eval "$acmd" && git add -A && git commit -qm A && git push -q 2>/dev/null)
  (cd B && eval "$bcmd")
  pred=$(cd B && $J.Predict . 2>/dev/null | tail -1)
  actual=$(cd B && git add -A && git commit -qm B && (git pull -q --no-rebase origin main >/dev/null 2>&1 && echo "merged cleanly" || echo "CONFLICT"))
  printf "%-42s | %-5s | %s\n" "$name" "$pred" "$actual"
  cd /; rm -rf "$d"
}

echo "== 1. Accuracy: plugin prediction vs. real git merge"
scenario "1 Same line (12 vs 12)"               'L 12 A12'               'L 12 B12'
scenario "2 Neighbouring lines (12 vs 13)"      'L 12 A12'               'L 13 B13'
scenario "3 One line apart (12 vs 14)"          'L 12 A12'               'L 14 B14'
scenario "4 Far apart (5 vs 20)"                'L 5 A5'                 'L 20 B20'
scenario "5 Different files"                    'echo y > Other.java'    'L 12 B12'
scenario "6 A deletes line 12, B edits 12"      'DEL 12'                 'L 12 B12'
scenario "7 A inserts after 12, B edits 12"     'INS 12'                 'L 12 B12'
scenario "8 A inserts after 12, B edits 14"     'INS 12'                 'L 14 B14'
scenario "9 B edits block 10-15, A edits 20"    'L 20 A20'               'for i in 10 11 12 13 14 15; do L $i B$i; done'
scenario "10 Both add same new file"            'echo a > New.java'      'echo b > New.java; git add New.java'
scenario "11 A renames file, B edits it"        'git mv App.java Main.java' 'L 12 B12'
scenario "12 Spaces in file name, same line"    'L 12 A12 "My Notes.txt"' 'L 12 B12 "My Notes.txt"'
scenario "13 First vs last line (1 vs 25)"      'L 1 A1'                 'L 25 B25'
scenario "14 Identical change on same line"     'L 12 SAME'              'L 12 SAME'

echo; echo "== 2 and 3. Speed (40 files x 300 lines)"
P=$(mktemp -d); cd "$P"
git init -q --bare remote.git; git -C remote.git symbolic-ref HEAD refs/heads/main
git clone -q remote.git A 2>/dev/null; cd A; git config user.name A; git config user.email a@x; git checkout -q -b main
for i in $(seq 1 40); do seq 1 300 | sed "s/^/f$i line /" > File$i.java; done
git add .; git commit -qm start; git push -q origin main 2>/dev/null; cd ..
git clone -q remote.git B; git -C B config user.name B; git -C B config user.email b@x
(cd B && L 150 mine File5.java)
(cd A && L 150 theirs File5.java && git commit -qam push && git push -q 2>/dev/null)
$J.Bench "$P/B" 50 2>/dev/null
$J.Latency "$P/B" "$P/A" ${PUSHES:-15} 2>/dev/null
rm -rf "$P" "$OUT"
