#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$HOME/termux-launcher"
FILE="$REPO_DIR/app/src/main/java/com/termux/app/AutoReplyActivity.java"
DEBUG_OUT="$HOME/storage/shared/Download/autoreply_debug.txt"

mkdir -p "$(dirname "$DEBUG_OUT")"
cd "$REPO_DIR"

{
  echo "=== AutoReplyActivity.java (líneas 90-255) ==="
  nl -ba "$FILE" | sed -n '90,255p'
  echo "=== AutoReplyActivity.java (líneas 645-695) ==="
  nl -ba "$FILE" | sed -n '645,695p'
} > "$DEBUG_OUT"

python3 - "$FILE" << 'PY'
import re, sys

path = sys.argv[1]
with open(path, "r", encoding="utf-8") as f:
    lines = f.readlines()

target_idx = None
for cand in [149, 148, 150, 147, 151, 146, 152]:
    if 1 <= cand <= len(lines) and ".addView(" in lines[cand - 1]:
        target_idx = cand - 1
        break

if target_idx is None:
    raise SystemExit("No se encontró .addView( cerca de la línea 149")

window = "".join(lines[target_idx:min(len(lines), target_idx + 6)])
pos = window.find(".addView(")
start = pos + len(".addView(")

depth = 1
arg_chars = []
for ch in window[start:]:
    if ch == "(":
        depth += 1
        arg_chars.append(ch)
    elif ch == ")":
        depth -= 1
        if depth == 0:
            break
        arg_chars.append(ch)
    elif ch == "," and depth == 1:
        break
    else:
        arg_chars.append(ch)

first_arg = "".join(arg_chars).strip()
indent = re.match(r"^[ \t]*", lines[target_idx]).group(0)

if re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", first_arg):
    guard = (
        f"{indent}if ({first_arg} != null && {first_arg}.getParent() instanceof android.view.ViewGroup) {{\n"
        f"{indent}    ((android.view.ViewGroup) {first_arg}.getParent()).removeView({first_arg});\n"
        f"{indent}}}\n"
    )
    lines.insert(target_idx, guard)
else:
    guard = (
        f"{indent}android.view.View _arChildFix = {first_arg};\n"
        f"{indent}if (_arChildFix != null && _arChildFix.getParent() instanceof android.view.ViewGroup) {{\n"
        f"{indent}    ((android.view.ViewGroup) _arChildFix.getParent()).removeView(_arChildFix);\n"
        f"{indent}}}\n"
    )
    lines[target_idx] = lines[target_idx].replace(first_arg, "_arChildFix", 1)
    lines.insert(target_idx, guard)

with open(path, "w", encoding="utf-8") as f:
    f.writelines(lines)

print(f"Parche aplicado en línea {target_idx + 1} sobre vista: {first_arg}")
PY

git diff "$FILE"

if [ -x "$REPO_DIR/compilar_launcher.sh" ]; then
    "$REPO_DIR/compilar_launcher.sh" "Fix AutoReplyActivity parent IllegalStateException"
else
    git add "$FILE"
    git commit -m "Fix AutoReplyActivity parent IllegalStateException"
    git push origin main
fi
