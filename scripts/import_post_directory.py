#!/usr/bin/env python3
"""Refresh the bundled object sample from the official Postal Index DBF and office cards."""

import argparse
import concurrent.futures
import json
from pathlib import Path
import re
import struct
import time
import subprocess
import zipfile

REGIONS = {
    "САМАРСКАЯ ОБЛАСТЬ": "SAM",
    "ТАТАРСТАН РЕСПУБЛИКА": "TAT",
    "МОСКВА": "MOW",
    "МОСКОВСКАЯ ОБЛАСТЬ": "MOS",
    "САНКТ-ПЕТЕРБУРГ": "SPE",
}
PRIORITY = ("443001", "445001", "420001", "423800", "443960", "420960", "190960", "140960", "140961", "108960")
TYPES = {"О": "OFFICE", "СЦ": "SORTING", "МСЦ": "SORTING", "АОПП": "SORTING",
         "СКЛАД ФФ": "WAREHOUSE", "БОНДОВЫЙ СКЛАД": "WAREHOUSE"}
DAYS = ("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
PAGE_DATA = re.compile(r'<script id="__NEXT_DATA__" type="application/json">(.*?)</script>', re.S)


def directory(archive):
    with zipfile.ZipFile(archive) as source:
        data = source.read(next(name for name in source.namelist() if name.lower().endswith(".dbf")))
    rows, header, size = struct.unpack_from("<IHH", data, 4)
    fields = {}
    offset = 1
    for col in range(32, header - 1, 32):
        name = data[col:col + 11].split(b"\0")[0].decode("ascii")
        width = data[col + 16]
        fields[name] = slice(offset, offset + width)
        offset += width
    objects = {}
    for row in range(rows):
        item = data[header + row * size:header + (row + 1) * size]
        if item[:1] != b" ":
            continue
        index, name, raw_type, region = (item[fields[key]].decode("cp866").strip()
                                         for key in ("INDEX", "OPSNAME", "OPSTYPE", "REGION"))
        if region in REGIONS and index.isascii() and re.fullmatch(r"\d{6}", index):
            if raw_type in TYPES or index in PRIORITY:
                objects[index] = (index, name, TYPES.get(raw_type, "SORTING"), REGIONS[region])
    return objects


def office(row):
    index, name, category, region = row
    url = "https://www.pochta.ru/offices/" + index
    for attempt in range(2):
        try:
            time.sleep(.16 + attempt * .4)
            page = subprocess.check_output(
                ["curl", "-fsSL", "--connect-timeout", "4", "--max-time", "10", url],
                stderr=subprocess.DEVNULL, encoding="utf-8",
            )
            match = PAGE_DATA.search(page)
            if not match:
                return None
            item = json.loads(match[1])["props"]["pageProps"].get("office")
            if not item or item.get("postalCode") != index or item.get("isClosed"):
                return None
            address = (item.get("address") or {}).get("fullAddress")
            if not address or len(address) > 240:
                return None
            schedule = []
            for day in item.get("workingHours") or []:
                ordinal = day.get("weekDayId", 0)
                first, last = day.get("beginWorkTime"), day.get("endWorkTime")
                if 1 <= ordinal <= 7 and first and last:
                    entry = f"{DAYS[ordinal - 1]} {first}–{last}"
                    lunches = [f"{x['beginLunchTime']}–{x['endLunchTime']}" for x in (day.get("lunches") or [])
                               if x.get("beginLunchTime") and x.get("endLunchTime")]
                    schedule.append(entry + (" (перерыв " + ", ".join(lunches) + ")" if lunches else ""))
            hours = "; ".join(schedule)
            if len(hours) > 300:
                hours = "; ".join(part.split(" (перерыв")[0] for part in schedule)
            label = f"Отделение {index}" if category == "OFFICE" else name.title()
            values = (index, label, address, region, category, hours, url)
            return [re.sub(r"[\t\r\n]+", " ", value) for value in values]
        except (OSError, ValueError, KeyError, TypeError, subprocess.CalledProcessError):
            continue
    return None


def main():
    args = argparse.ArgumentParser()
    args.add_argument("archive", type=Path, help="Local Pindx ZIP from the official catalog")
    args.add_argument("output", type=Path)
    args.add_argument("--per-region", type=int, default=26)
    parsed = args.parse_args()
    objects = directory(parsed.archive)
    candidates = {code: objects[code] for code in PRIORITY if code in objects}
    for reg in REGIONS.values():
        for kind, limit in (("OFFICE", parsed.per_region), ("SORTING", 7), ("WAREHOUSE", 3)):
            relevant = sorted(row for row in objects.values() if row[2:] == (kind, reg))
            candidates.update((row[0], row) for row in relevant[:limit])
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
        records = [item for item in pool.map(office, sorted(candidates.values())) if item]
    header = "code\tname\taddress\tregion\ttype\thours\tsource\n"
    if not records:
        raise SystemExit("No official cards fetched; the previous snapshot was retained.")
    parsed.output.write_text(header + "".join("\t".join(r) + "\n" for r in records), encoding="utf-8")
    print(f"Official cards with verified addresses: {len(records)}/{len(candidates)}.")


if __name__ == "__main__":
    main()
