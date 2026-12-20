#!/usr/bin/env bash
exec python3 - "$0" "$@" <<'PY'
import argparse
import socket
import sys
from pathlib import Path

script = Path(sys.argv[1]).resolve()
ranges = (37481, 38671)
parser = argparse.ArgumentParser(prog=script.name)
parser.add_argument("start", nargs="?", type=int, choices=ranges)
parser.add_argument("--check-only", action="store_true")
args = parser.parse_args(sys.argv[2:])
names = ("APP_PORT", "KC_PORT", "JENKINS_PORT", "GRAFANA_PORT", "PROM_PORT")

for first in ([args.start] if args.start else ranges):
    try:
        for port in range(first, first + len(names)):
            with socket.socket() as sock:
                sock.bind(("127.0.0.1", port))
    except OSError as error:
        print(f"Cannot bind 127.0.0.1:{port}: {error}", file=sys.stderr)
        continue

    content = "".join(f"{name}={port}\n" for port, name in enumerate(names, first))
    if not args.check_only:
        path = script.parent.parent / ".env"
        try:
            with path.open("x") as file:
                file.write(content)
        except FileExistsError:
            if not path.is_file() or path.read_text() != content:
                sys.exit("Different .env exists. Move it before retrying.")
    print(content, end="")
    break
else:
    sys.exit("No available port range.")
PY
