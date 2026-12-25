"""Checks a translation against the English texts, without a build.

Usage: python3 tools/check_translation.py <folder, such as values-pl> [...]
Faults must be fixed. A "long" line is only a hint: the text is much wider than the English and the
Ukrainian one, so it may be cut off where space is tight.
"""
import re
import sys
import unicodedata
import xml.etree.ElementTree as ET
from pathlib import Path

RES = Path(__file__).resolve().parent.parent / "app/src/main/res"
SLOT = re.compile(r"%(?:\d+\$)?[-#+0,(]*\d*(?:\.\d+)?[sdf]")
QUANTITIES = {
    "one few many other": "uk ru pl be cs sk lt",
    "zero one other": "lv",
    "one many other": "fr es it pt",
    "other": "ja ko zh",
}
SHORT = 26  # Texts up to this length stand in cards, buttons and headings


def read(folder):
    root = ET.parse(RES / folder / "strings.xml").getroot()
    texts, plurals, twice = {}, {}, []
    for element in root:
        name = element.get("name")
        if name in texts or name in plurals:
            twice.append(name)
        if element.tag == "string":
            texts[name] = element.text or ""
        elif element.tag == "plurals":
            plurals[name] = {item.get("quantity"): item.text or "" for item in element}
    return texts, plurals, twice


def width(text):
    text = SLOT.sub("00", text.replace("%%", "%").replace("\\'", "'").replace("\\u0020", " "))
    return sum(2 if unicodedata.east_asian_width(c) in "WF" else 1 for c in text)


def slots(text):
    return sorted(SLOT.findall(text.replace("%%", "")))  # A bare percent sign may come and go


def wrong_with(text):
    if re.search(r"(?<!\\)'", text):
        yield "an apostrophe without a backslash"
    if re.search(r'(?<!\\)"', text):
        yield "a straight quotation mark without a backslash"
    if text != text.strip():
        yield "a bare space at an end (write \\u0020)"
    if not text.strip():
        yield "empty"


def check(folder):
    here, here_plurals, _ = read("values")
    beside = read("values-uk")[0]
    there, plurals, twice = read(folder)
    language = re.split(r"[-+]", folder.replace("b+", ""))[1]
    faults, long = [f"{name}: twice" for name in twice], []
    for name in here.keys() | here_plurals.keys():
        if name not in there and name not in plurals:
            faults.append(f"{name}: missing")
    for name in there.keys() | plurals.keys():
        if name not in here and name not in here_plurals:
            faults.append(f"{name}: not in English")
    for name, text in there.items():
        if name not in here:
            continue
        faults += [f"{name}: {fault}: {text}" for fault in wrong_with(text)]
        if slots(text) != slots(here[name]):
            faults.append(f"{name}: other placeholders than {slots(here[name])}: {text}")
        room = max(width(here[name]), width(beside.get(name, "")))
        if width(here[name]) <= SHORT and width(text) > max(room * 1.2, room + 2):
            long.append(f"{name}: {width(text)} for {room}: {text}  (English: {here[name]})")
    needed = next((k for k, v in QUANTITIES.items() if language in v.split()), "one other").split()
    for name, forms in plurals.items():
        if set(forms) != set(needed):
            faults.append(f"{name}: has {sorted(forms)}, needs {needed}")
        for quantity, text in forms.items():
            faults += [f"{name}[{quantity}]: {fault}: {text}" for fault in wrong_with(text)]
            if name in here_plurals and slots(text) != slots(here_plurals[name]["other"]):
                faults.append(f"{name}[{quantity}]: other placeholders: {text}")
    print(f"{folder}: {len(there)} texts, {len(faults)} faults, {len(long)} long")
    for line in sorted(faults):
        print("  FAULT", line)
    for line in sorted(long):
        print("  long ", line)
    return len(faults)


if __name__ == "__main__":
    sys.exit(1 if sum(check(folder) for folder in sys.argv[1:]) else 0)
