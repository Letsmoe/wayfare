#!/usr/bin/env python3
"""Builds Wayfare's per-country map data from an OpenStreetMap extract.

The app downloads one small file per country instead of asking the public Overpass servers,
which are often busy. The file holds:

- every named railway, subway, light rail and tram station, with the kinds of transit it serves;
- cities and towns as points, with their population where OSM knows it;
- simplified outlines of administrative regions at the levels listed in countries.json.

Each of these is its own file, so a game in one city downloads that country's stations and the
region levels it uses, not every municipality of the country:

    <code>-stations.json.gz        stations and places
    <code>-regions-<level>.json.gz one admin level
    <code>.meta.json               what the files contain, for the index the app reads first

Coordinates are integer microdegrees, and outlines are delta-encoded, so the gzipped file stays
small (a few hundred KB to a few MB). The data is derived from OpenStreetMap and published under
the ODbL like its source.

Usage: build.py <code> <extract.osm.pbf> <out-dir>   (see countries.json for codes)
Needs: pip install osmium
"""

import datetime
import gzip
import json
import math
import sys
from pathlib import Path

import osmium

HERE = Path(__file__).parent

# Station kinds as bit flags, so one station can serve several (an S-Bahn and U-Bahn stop).
RAIL, SUBWAY, LIGHT_RAIL, TRAM = 1, 2, 4, 8

# Simplification tolerance per admin level: states can be coarse, city districts must not be.
TOLERANCE_M = {2: 500, 3: 300, 4: 200, 5: 120, 6: 75, 7: 50, 8: 40, 9: 25, 10: 20}

# Nodes of one station with the same name closer than this are merged into one station.
MERGE_METERS = 400


def station_kinds(tags):
    """The transit kinds a node serves, or 0 if it is not a station Wayfare uses."""
    railway = tags.get("railway")
    if railway == "tram_stop":
        return TRAM
    if railway not in ("station", "halt"):
        return 0
    kinds = 0
    station = tags.get("station")
    if station == "subway" or tags.get("subway") == "yes":
        kinds |= SUBWAY
    if station == "light_rail" or tags.get("light_rail") == "yes":
        kinds |= LIGHT_RAIL
    if tags.get("tram") == "yes":
        kinds |= TRAM
    if station in (None, "train") or tags.get("train") == "yes":
        if station not in ("subway", "light_rail", "monorail", "funicular", "miniature"):
            kinds |= RAIL
    if tags.get("usage") == "tourism" or station == "miniature":
        return 0
    return kinds


def e6(value):
    return int(round(value * 1_000_000))


def simplify(ring, tolerance_m):
    """Douglas-Peucker on a closed ring of (lat_e6, lon_e6), in a local flat projection."""
    if len(ring) < 5:
        return ring
    lat0 = ring[0][0] / 1e6
    kx = 0.111195 * math.cos(math.radians(lat0))
    ky = 0.111195
    xs = [p[1] * kx for p in ring]
    ys = [p[0] * ky for p in ring]
    keep = [False] * len(ring)
    keep[0] = keep[-1] = True
    stack = [(0, len(ring) - 1)]
    while stack:
        start, end = stack.pop()
        ax, ay, bx, by = xs[start], ys[start], xs[end], ys[end]
        dx, dy = bx - ax, by - ay
        length2 = dx * dx + dy * dy
        farthest, farthest_d = -1, tolerance_m
        for i in range(start + 1, end):
            if length2 == 0:
                t = 0.0
            else:
                t = max(0.0, min(1.0, ((xs[i] - ax) * dx + (ys[i] - ay) * dy) / length2))
            cx, cy = ax + t * dx - xs[i], ay + t * dy - ys[i]
            d = math.hypot(cx, cy)
            if d > farthest_d:
                farthest, farthest_d = i, d
        if farthest >= 0:
            keep[farthest] = True
            stack.append((start, farthest))
            stack.append((farthest, end))
    return [p for p, k in zip(ring, keep) if k]


def encode_ring(ring):
    """[lat0, lon0, dlat1, dlon1, ...]: deltas make the numbers short, so the JSON gzips well."""
    out = [ring[0][0], ring[0][1]]
    for (lat_a, lon_a), (lat_b, lon_b) in zip(ring, ring[1:]):
        out += [lat_b - lat_a, lon_b - lon_a]
    return out


class Collector(osmium.SimpleHandler):
    def __init__(self, levels):
        super().__init__()
        self.levels = levels
        self.stations = []
        self.places = []
        self.regions = {level: [] for level in levels}
        self.bbox = [math.inf, math.inf, -math.inf, -math.inf]

    def node(self, n):
        name = n.tags.get("name")
        if not name or not n.location.valid():
            return
        place = n.tags.get("place")
        if place in ("city", "town"):
            population = n.tags.get("population", "").replace(",", "").replace(".", "").strip()
            self.places.append([
                "n%d" % n.id, name, e6(n.location.lat), e6(n.location.lon), place,
                int(population) if population.isdigit() else None,
            ])
        kinds = station_kinds(n.tags)
        if kinds:
            self.stations.append([n.id, name, e6(n.location.lat), e6(n.location.lon), kinds])

    def area(self, a):
        if a.from_way() or a.tags.get("boundary") != "administrative":
            return
        level = a.tags.get("admin_level")
        name = a.tags.get("name")
        if level not in self.levels or not name:
            return
        tolerance = TOLERANCE_M.get(int(level), 50)
        rings = []
        try:
            for outer in a.outer_rings():
                rings.append([(e6(p.lat), e6(p.lon)) for p in outer])
                for inner in a.inner_rings(outer):
                    rings.append([(e6(p.lat), e6(p.lon)) for p in inner])
        except osmium.InvalidLocationError:
            return
        simplified = [simplify(ring, tolerance) for ring in rings]
        simplified = [r[:-1] if r[0] == r[-1] else r for r in simplified]
        simplified = [r for r in simplified if len(r) >= 3]
        if not simplified:
            return
        points = [p for ring in simplified for p in ring]
        box = [min(p[0] for p in points), min(p[1] for p in points), max(p[0] for p in points), max(p[1] for p in points)]
        self.bbox = [min(self.bbox[0], box[0]), min(self.bbox[1], box[1]), max(self.bbox[2], box[2]), max(self.bbox[3], box[3])]
        self.regions[level].append(["r%d" % a.orig_id(), name, box, [encode_ring(r) for r in simplified]])


def merge_stations(stations):
    """One station per name and place: OSM often maps each line's platform as its own node."""
    merged = []
    by_name = {}
    for station in sorted(stations, key=lambda s: s[0]):
        node_id, name, lat, lon, kinds = station
        twin = None
        for other in by_name.get(name, []):
            dy = (other[2] - lat) * 0.111195
            dx = (other[3] - lon) * 0.111195 * math.cos(math.radians(lat / 1e6))
            if math.hypot(dx, dy) < MERGE_METERS:
                twin = other
                break
        if twin:
            twin[4] |= kinds
        else:
            entry = ["n%d" % node_id, name, lat, lon, kinds]
            merged.append(entry)
            by_name.setdefault(name, []).append(entry)
    return merged


def main():
    code, extract, out_dir = sys.argv[1], sys.argv[2], Path(sys.argv[3])
    config = next(c for c in json.loads((HERE / "countries.json").read_text())["countries"] if c["code"] == code)
    collector = Collector(set(config["region_levels"]))
    # Areas need node locations; "flex_mem" picks a sparse or dense index by file size.
    collector.apply_file(extract, locations=True, idx="flex_mem")
    stations = merge_stations(collector.stations)
    for station in stations:
        lat, lon = station[2], station[3]
        collector.bbox = [min(collector.bbox[0], lat), min(collector.bbox[1], lon), max(collector.bbox[2], lat), max(collector.bbox[3], lon)]
    out_dir.mkdir(parents=True, exist_ok=True)
    common = {
        "format": 2,
        "country": code,
        "generated": datetime.date.today().isoformat(),
        "license": "ODbL 1.0. © OpenStreetMap contributors. https://www.openstreetmap.org/copyright",
    }
    layers = []
    station_file = write(out_dir / f"{code}-stations.json.gz", {
        **common,
        "station_kinds": {"rail": RAIL, "subway": SUBWAY, "light_rail": LIGHT_RAIL, "tram": TRAM},
        "stations": stations,
        "places": sorted(collector.places, key=lambda p: p[1]),
    })
    layers.append({"layer": "stations", "file": station_file.name, "count": len(stations),
                   "places": len(collector.places), "bytes": station_file.stat().st_size})
    for level, label in config["region_levels"].items():
        regions = sorted(collector.regions[level], key=lambda r: r[1])
        region_file = write(out_dir / f"{code}-regions-{level}.json.gz", {**common, "level": int(level), "label": label, "regions": regions})
        layers.append({"layer": "regions", "level": int(level), "label": label, "file": region_file.name,
                       "count": len(regions), "bytes": region_file.stat().st_size})
    meta = {"code": code, "name": config["name"], "generated": common["generated"], "bbox": collector.bbox, "layers": layers}
    (out_dir / f"{code}.meta.json").write_text(json.dumps(meta, ensure_ascii=False, indent=1))
    for layer in layers:
        print(f"{code}: {layer['file']}: {layer['count']} entries, {layer['bytes'] // 1024} KB")


def write(path, data):
    with gzip.open(path, "wt", encoding="utf-8", compresslevel=9) as f:
        json.dump(data, f, ensure_ascii=False, separators=(",", ":"))
    return path


if __name__ == "__main__":
    main()
