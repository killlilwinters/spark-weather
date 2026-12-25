"""Gives DotGothic16 Cyrillic letters as wide as its Latin ones.

The original has Russian letters only, drawn twice as wide for Japanese text, and lacks the
Ukrainian і, ї, є and ґ. Letters that look like Latin ones reuse those; the rest is drawn here on
the font's own grid: 7 of 8 columns, capitals 13 rows high, small letters 9.

Usage: python cyrillic_dotgothic16.py original.ttf out.ttf   (needs fonttools)
"""
import sys

from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.ttLib import TTFont

SAME = dict(zip("АВЕІЇКМНОРСТХЁаеіїорсухё", "ABEIÏKMHOPCTXËaeiïopcyxë"))


def rows(text):
    """'#..x3 ##.' is three rows of '#..' and one of '##.'."""
    out = []
    for part in text.split():
        row, _, times = part.partition("x")
        out += [row] * int(times or 1)
    return out


# Rows from top to bottom. The first number is how many rows hang below the baseline.
DRAWN = {
    "Б": (0, "####### #......x4 #####.. #....#. #.....#x4 #....#. #####.."),
    "Г": (0, "####### #......x12"),
    "Ґ": (0, "......#x2 ####### #......x12"),
    "Д": (1, "..####. ..#..#.x7 .#...#.x4 ####### #.....#"),
    "Є": (0, "..###.. .#...#. #.....# #......x3 #####.. #......x3 #.....# .#...#. ..###.."),
    "Ж": (0, "#..#..#x3 .#.#.#.x2 ..###..x3 .#.#.#.x2 #..#..#x3"),
    "З": (0, "..###.. .#...#. #.....# ......#x2 .....#. ..###.. .....#. ......#x2 #.....# .#...#. ..###.."),
    "И": (0, "#.....#x2 #....##x2 #...#.#x2 #..#..#x2 #.#...#x2 ##....#x2 #.....#"),
    "Й": (0, "..#.#.. ...#... ....... #.....#x2 #....##x2 #...#.# #..#..# #.#...#x2 ##....#x2 #.....#"),
    "Л": (0, "..##### ..#...#x8 .#....#x3 #.....#"),
    "П": (0, "####### #.....#x12"),
    "У": (0, "#.....#x3 .#...#.x3 ..#.#..x2 ...#...x3 ..#.... ##....."),
    "Ф": (0, "...#... ..###.. .#.#.#. #..#..#x5 .#.#.#. ..###.. ...#...x3"),
    "Ц": (1, "#....#.x12 ####### ......#"),
    "Ч": (0, "#.....#x6 .#....# ..##### ......#x5"),
    "Ш": (0, "#..#..#x12 #######"),
    "Щ": (1, "#..#..#x12 ####### ......#"),
    "Ь": (0, "#......x6 #####.. #....#. #.....#x3 #....#. #####.."),
    "Ю": (0, "#...##. #..#..#x5 ####..# #..#..#x5 #...##."),
    "Я": (0, "..##### .#....# #.....#x3 .#....# ..##### ..#...# .#....#x3 #.....#x2"),
    "Ъ": (0, "##..... .#.....x5 .####.. .#...#. .#....#x3 .#...#. .####.."),
    "Ы": (0, "#.....#x6 ###...# #..#..#x5 ###...#"),
    "Э": (0, "..###.. .#...#. #.....# ......#x3 ..##### ......#x3 #.....# .#...#. ..###.."),
    "б": (0, ".....#. ..###.. .#..... #...... #.###.. ##...#. #.....#x5 .#...#. ..###.."),
    "в": (0, "#####.. #....#.x3 #####.. #....#. #.....#x2 ######."),
    "г": (0, "######. #......x8"),
    "ґ": (0, ".....#.x2 ######. #......x8"),
    "д": (1, "..####. ..#..#.x5 .#...#.x2 ####### #.....#"),
    "є": (0, "..###.. .#...#. #.....# #...... #####.. #...... #.....# .#...#. ..###.."),
    "ж": (0, "#..#..#x2 .#.#.#. ..###..x3 .#.#.#. #..#..#x2"),
    "з": (0, ".####.. #....#. .....#.x2 ..###.. .....#.x2 #....#. .####.."),
    "и": (0, "#.....# #....##x2 #...#.# #..#..# #.#...# ##....#x2 #.....#"),
    "й": (0, "..#.#.. ...#... ....... #.....# #....##x2 #...#.# #..#..# #.#...# ##....#x2 #.....#"),
    "к": (0, "#....#. #...#.. #..#... #.#.... ##..... #.#.... #..#... #...#.. #....#."),
    "л": (0, "..##### ..#...#x5 .#....#x2 #.....#"),
    "м": (0, "#.....# ##...##x2 #.#.#.#x2 #..#..#x2 #.....#x2"),
    "н": (0, "#.....#x4 ####### #.....#x4"),
    "п": (0, "####### #.....#x8"),
    "т": (0, "####### ...#...x8"),
    "ф": (1, "...#...x3 ..###.. .#.#.#. #..#..#x5 .#.#.#. ..###.. ...#..."),
    "ц": (1, "#....#.x8 ####### ......#"),
    "ч": (0, "#.....#x4 .#....# ..##### ......#x3"),
    "ш": (0, "#..#..#x8 #######"),
    "щ": (1, "#..#..#x8 ####### ......#"),
    "ь": (0, "#......x4 #####.. #....#. #.....# #....#. #####.."),
    "ю": (0, "#...##. #..#..#x3 ####..# #..#..#x3 #...##."),
    "я": (0, "..##### .#....#x3 ..##### ...#..# ..#...# .#....# #.....#"),
    "ъ": (0, "##..... .#.....x3 .####.. .#...#. .#....# .#...#. .####.."),
    "ы": (0, "#.....#x4 ###...# #..#..#x3 ###...#"),
    "э": (0, "..###.. .#...#. #.....# ......# ..##### ......# #.....# .#...#. ..###.."),
}

# The font's own edges: its dots are a little larger than their distance, so that they join up
WIDTH, LEFT, BASE, STEP, DOT = 500, 28, -28, 61.95, 73


def outline(below, art):
    pen = TTGlyphPen(None)
    grid = rows(art)
    height = len(grid)
    dots = {(x, height - 1 - y - below) for y, row in enumerate(grid) for x, c in enumerate(row) if c == "#"}

    def bar(x0, y0, x1, y1):
        l, r = round(LEFT + x0 * STEP), round(LEFT + x1 * STEP) + DOT
        b, t = round(BASE + y0 * STEP), round(BASE + y1 * STEP) + DOT
        pen.moveTo((l, b)); pen.lineTo((l, t)); pen.lineTo((r, t)); pen.lineTo((r, b)); pen.closePath()

    drawn = set()
    for dx, dy in ((1, 0), (0, 1)):
        for x, y in sorted(dots):
            if (x - dx, y - dy) in dots:
                continue
            run = [(x, y)]
            while (run[-1][0] + dx, run[-1][1] + dy) in dots:
                run.append((run[-1][0] + dx, run[-1][1] + dy))
            if len(run) > 1 or (dy and run[0] not in drawn):
                bar(*run[0], *run[-1])
                drawn.update(run)
    return pen.glyph()


def main(source, target):
    font = TTFont(source)
    names = font.getBestCmap()
    new = {}
    order = font.getGlyphOrder()
    for letter, (below, art) in DRAWN.items():
        assert all(len(row) == 7 for row in rows(art)), letter
        name = "cyr%04X" % ord(letter)
        glyph = outline(below, art)
        font["glyf"][name] = glyph
        glyph.recalcBounds(font["glyf"])
        glyph.flags[0] |= 0x40  # overlapping contours
        font["hmtx"][name] = (WIDTH, glyph.xMin)
        font["vmtx"][name] = font["vmtx"][names[ord("H")]]
        new[ord(letter)] = name
    for letter, latin in SAME.items():
        new[ord(letter)] = names[ord(latin)]
    font.setGlyphOrder(order + [n for n in new.values() if n not in order])
    for table in font["cmap"].tables:
        if table.isUnicode() and table.format != 14:
            table.cmap.update(new)
    if "DSIG" in font:
        del font["DSIG"]
    font.save(target)


main(*sys.argv[1:])
