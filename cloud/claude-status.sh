#!/bin/bash
# Shows what Claude is doing on the TVs ("Claude is fixing it" panel), via tv-config.json (served on port 6083).
#   claude-status.sh "Restarting the sound service…" [percent]    show or update the panel
#   claude-status.sh --done                                          hide it
F=${CCRD_TV_CONFIG:-/opt/ccrd/tv/tv-config.json}
[ -s "$F" ] || { mkdir -p "$(dirname "$F")" && echo '{}' > "$F" && chmod 644 "$F"; } || exit 1
python3 - "$F" "$@" <<'EOF'
import json, os, sys
f, args = sys.argv[1], sys.argv[2:]
d = json.load(open(f))
if not args or args[0] == "--done": d.pop("claude_status", None)
else:
    s = {"text": args[0][:80]}
    if len(args) > 1: s["progress"] = max(0, min(100, int(args[1])))
    d["claude_status"] = s
t = f + ".tmp"; json.dump(d, open(t, "w"), indent=1); os.chmod(t, os.stat(f).st_mode & 0o777); os.replace(t, f)
EOF
