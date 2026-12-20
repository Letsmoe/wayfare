#!/usr/bin/env python3
"""Merges the per-country <code>.meta.json files into index.json, the first file the app reads.

Usage: index.py <dir-with-meta-files> <base-url-of-the-files>
"""

import datetime
import json
import sys
from pathlib import Path


def main():
    directory, base_url = Path(sys.argv[1]), sys.argv[2].rstrip("/")
    countries = [json.loads(p.read_text()) for p in sorted(directory.glob("*.meta.json"))]
    for country in countries:
        for layer in country["layers"]:
            if "file" in layer:
                layer["url"] = f"{base_url}/{layer['file']}"
            for tile in layer.get("tiles", []):
                tile["url"] = f"{base_url}/{tile['file']}"
    index = {
        "format": 2,
        "generated": datetime.date.today().isoformat(),
        "license": "ODbL 1.0. © OpenStreetMap contributors. https://www.openstreetmap.org/copyright",
        "countries": countries,
    }
    (directory / "index.json").write_text(json.dumps(index, ensure_ascii=False, indent=1))
    print(f"index.json: {len(countries)} countries")


if __name__ == "__main__":
    main()
