#!/usr/bin/env python3
"""Rebuild a self-contained HTML file from the checked-in web source."""
import argparse
import base64
import re
from pathlib import Path

IMAGE = re.compile(rb'"(assets/[a-zA-Z0-9_-]+\.(gif|webp))"')
MIME = {b"gif": b"image/gif", b"webp": b"image/webp"}


def bundle(source: Path) -> bytes:
    source = source.resolve()
    html = source.read_bytes()
    def embed(match: re.Match) -> bytes:
        asset = source.parent / match[1].decode("ascii")
        return b'"data:' + MIME[match[2]] + b';base64,' + base64.b64encode(asset.read_bytes()) + b'"'
    return IMAGE.sub(embed, html)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_bytes(bundle(args.source))
