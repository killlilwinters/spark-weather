#!/usr/bin/env python3
"""Builds core/data/src/main/assets/airports.tsv from OurAirports' airports.csv (public domain).

    curl -o <empty dir>/airports.csv https://davidmegginson.github.io/ourairports-data/airports.csv
    python3 -I tools/build_airports.py <empty dir>/airports.csv core/data/src/main/assets/airports.tsv

Kept: airports with an IATA code that either have scheduled service or are large or medium sized.
The second half matters for airports whose service is suspended, such as Kyiv Boryspil (KBP).
Columns: IATA, ICAO, name, city, country code, latitude, longitude, size (L, M or S).
"""
import csv
import re
import sys

SIZES = {"large_airport": "L", "medium_airport": "M"}


# Airports listed under a suburb, but searched for by the city they serve
CITIES = {"KBP": "Kyiv (Boryspil)"}


def clean(value):
    return " ".join(value.split())


def code(value, length):
    value = value.strip().upper()
    return value if re.fullmatch("[A-Z0-9]{%d}" % length, value) else ""


def main(source, target):
    rows = {}
    with open(source, encoding="utf-8", newline="") as file:
        for row in csv.DictReader(file):
            iata = code(row["iata_code"], 3)
            kind = row["type"]
            if not iata or kind == "closed":
                continue
            if row["scheduled_service"] != "yes" and kind not in SIZES:
                continue
            icao = next(
                filter(None, (code(row[key], 4) for key in ("icao_code", "gps_code", "ident"))), ""
            )
            line = "\t".join([
                iata,
                icao,
                clean(row["name"]),
                CITIES.get(iata) or clean(row["municipality"]),
                clean(row["iso_country"]),
                "%.4f" % float(row["latitude_deg"]),
                "%.4f" % float(row["longitude_deg"]),
                SIZES.get(kind, "S"),
            ])
            # One row per IATA code: the busier airport wins
            rank = (row["scheduled_service"] == "yes", {"L": 2, "M": 1}.get(SIZES.get(kind), 0))
            if iata not in rows or rank > rows[iata][0]:
                rows[iata] = (rank, line)
    with open(target, "w", encoding="utf-8", newline="\n") as file:
        file.writelines(rows[key][1] + "\n" for key in sorted(rows))
    print(len(rows), "airports")


if __name__ == "__main__":
    main(*sys.argv[1:3])
