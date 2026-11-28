#!/bin/bash
# The publication check: this repository is public, and nothing in it may be a secret, a path on somebody's
# machine or a dependency on a private repository. Run it before every commit.
#
#   itb/check-public.sh
#
# It reads the files git tracks or would track (not the ignored ones) and the lines added by the commits that
# origin/main does not have, and exits non-zero, naming file and line, when it finds
#
#   home-path     an absolute path in a user's home directory or in a session scratch directory
#   private-key   a PEM private key block
#   link-out      a Markdown link whose target is outside the repository's directory
#   private-repo  the name of the private repository that holds the reference adapter: anywhere in a file under
#                 itb/ that is not Markdown, and as part of a path in any script, source, test or compose file
#
# Naming that repository in prose (README, specs, acceptance record, openspec/config.yaml) is allowed.
# The patterns are put together from pieces below, so that this file passes its own check.
set -euo pipefail
cd "$(git -C "$(dirname "$0")" rev-parse --show-toplevel)"

exec python3 - <<'PY'
import os, re, subprocess, sys

PRIVATE = "maestro" + "-tutorial"
HOME = re.compile("(/Us" + "ers/[A-Za-z0-9._-]+/|/ho" + "me/[A-Za-z0-9._-]+/|/tmp/cl" + "aude-)")
KEY = re.compile("-----BEGIN [A-Z ]*PRIV" + "ATE KEY-----")
LINK = re.compile(r"\]\(<?([^)\s>]+)")
CODE = (".sh", ".py", ".mjs", ".js", ".java", ".xml", ".yml", ".yaml", ".json", ".properties")

def git(*args):
    return subprocess.run(("git",) + args, check=True, capture_output=True, text=True, errors="replace").stdout

findings = []
def found(where, rule, text):
    findings.append("%s: %s: %s" % (where, rule, text.strip()[:120]))

def check_line(path, where, line):
    if HOME.search(line):
        found(where, "home-path", line)
    if KEY.search(line):
        found(where, "private-key", "a PEM private key block")
    markdown = path.endswith(".md")
    if PRIVATE in line and not markdown:
        if path.startswith("itb/"):
            found(where, "private-repo", line)
        elif path.endswith(CODE) and not path.startswith("openspec/") and (PRIVATE + "/") in line:
            found(where, "private-repo", line)
    if markdown:
        for target in LINK.findall(line):
            if re.match(r"[a-zA-Z][a-zA-Z0-9+.-]*:", target) or target.startswith("#"):
                continue
            target = target.split("#")[0]
            resolved = os.path.normpath(os.path.join(os.path.dirname(path), target))
            if os.path.isabs(target) or resolved == ".." or resolved.startswith("../"):
                found(where, "link-out", target)

files = [f for f in git("ls-files", "--cached", "--others", "--exclude-standard", "-z").split("\0") if f]
checked = 0
for path in files:
    if not os.path.isfile(path):
        continue                      # deleted in the working tree
    try:
        with open(path, encoding="utf-8") as handle:
            lines = handle.read().split("\n")
    except UnicodeDecodeError:
        continue                      # binary
    checked += 1
    for number, line in enumerate(lines, 1):
        check_line(path, "%s:%d" % (path, number), line)
print("checked %d files (tracked, or not ignored)" % checked)

try:
    commits = git("rev-list", "--reverse", "origin/main..HEAD").split()
    print("commits that origin/main does not have: %d" % len(commits))
except subprocess.CalledProcessError:
    commits = git("rev-list", "--reverse", "HEAD").split()
    print("no origin/main: checking all %d commits" % len(commits))
for commit in commits:
    print("  " + git("log", "-1", "--format=%h %s", commit).strip())
    path, number = "", 0
    for line in git("show", "--format=", "--unified=0", "--no-color", commit).split("\n"):
        if line.startswith("+++ "):
            path = line[6:] if line.startswith("+++ b/") else ""
        elif line.startswith("@@"):
            number = int(re.search(r"\+(\d+)", line).group(1)) - 1
        elif line.startswith("+") and path:
            number += 1
            check_line(path, "%s %s:%d" % (commit[:7], path, number), line[1:])

if findings:
    print("\nNOT PUBLISHABLE: %d finding(s)" % len(findings))
    for finding in dict.fromkeys(findings):
        print("  " + finding)
    sys.exit(1)
print("ok: nothing found")
PY
