"""Gives DotGothic16 the letters that Spark's languages need, on the font's own grid of dots.

- Cyrillic as wide as the Latin letters. The original has only some of the letters, drawn twice as wide
  for Japanese text. Letters that look like Latin ones reuse those; the rest is drawn here: 7 of 8
  columns, capitals 13 rows high, small letters 9.
- Latin letters with the marks it lacks, put together from its own letters. Under a mark a capital is
  11 rows high, as in the original.
- Korean syllables and simplified Chinese characters from GNU Unifont (unifont.hex), drawn on 16 rows
  with thin strokes as well, and under the SIL Open Font License 1.1 too. Characters outside the
  national standard sets (KS X 1001, GB 2312) are left to the phone's font.

Usage: python extend_dotgothic16.py original.ttf unifont.hex out.ttf
(needs fonttools and Pillow)
"""
import sys
from itertools import groupby

from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.ttLib import TTFont
from fontTools.ttLib.tables._c_m_a_p import CmapSubtable
from PIL import Image, ImageDraw, ImageFont

SAME = dict(zip("АВЕІЇКМНОРСТХЁаеіїорсухёһ", "ABEIÏKMHOPCTXËaeiïopcyxëh"))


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
    "Ў": (0, ".#...#. ..###.. ....... #.....#x2 .#...#.x3 ..#.#..x2 ...#...x2 ..#.... ##....."),
    "ў": (0, ".#...#. ..###.. ....... #.....#x3 .#...#.x2 ..#.#..x2 ...#... ##....."),
    "Ә": (0, "..###.. .#...#. #.....# ......#x3 ####### #.....#x4 .#...#. ..###.."),
    "ә": (0, "..###.. .#...#. ......# ......# ####### #.....#x2 .#...#. ..###.."),
    "Ғ": (0, ".###### .#.....x5 #####.. .#.....x6"),
    "ғ": (0, ".###### .#.....x3 #####.. .#.....x4"),
    "Қ": (2, "#....#. #...#..x2 #..#... #.#....x2 ##..... #.#....x2 #..#... #...#..x2 #....## ......#x2"),
    "қ": (2, "#....#. #...#.. #..#... #.#.... ##..... #.#.... #..#... #...#.. #....## ......#x2"),
    "Ң": (2, "#....#.x6 ######. #....#.x5 #....## ......#x2"),
    "ң": (2, "#....#.x4 ######. #....#.x3 #....## ......#x2"),
    "Ө": (0, "..###.. .#...#. #.....#x4 ####### #.....#x4 .#...#. ..###.."),
    "ө": (0, "..###.. .#...#. #.....#x2 ####### #.....#x2 .#...#. ..###.."),
    "Ұ": (0, "#.....#x3 .#...#.x2 ..#.#..x2 ...#... .#####. ...#...x4"),
    "ұ": (2, "#.....#x2 .#...#.x2 ..#.#..x2 ...#...x2 .#####. ...#...x2"),
    "Ү": (0, "#.....#x3 .#...#.x2 ..#.#..x2 ...#...x6"),
    "ү": (2, "#.....#x2 .#...#.x2 ..#.#..x2 ...#...x5"),
    "Һ": (0, "#......x5 #.###.. ##...#. #.....#x6"),
    "≤": (0, ".....## ...##.. .##.... #...... .##.... ...##.. .....## ....... #######"),
    "≥": (0, "##..... ..##... ....##. ......# ....##. ..##... ##..... ....... #######"),
}

# Marks that stand above a letter, in rows 13 to 11 over the baseline
ABOVE = {
    "acute": "...##.. ...#... ..#....",
    "caron": ".#...#. ..#.#.. ...#...",
    "breve": ".#...#. ..###.. .......",
    "macron": "....... .#####. .......",
    "dot": "...#... ...#... .......",
    "ring": "..###.. ..#.#.. ..###..",
    "double": "..#..#. .#..#.. .......",
}
# Marks below it, in rows -1 and -2
BELOW = {
    "ogonek": "....#.. .....##",
    "cedilla": "...##.. ..##...",
    "comma": "...##.. ..#....",
}
MARKED = {
    "acute": ("ćńśźĺŕĆŃŚŹĹŔ", "cnszlrCNSZLR"),
    "caron": ("čěňřČĎĚŇŘŤ", "cenrCDENRT"),
    "breve": ("ğĞ", "gG"),
    "macron": ("āēīōūĀĒĪŌŪ", "aeıouAEIOU"),
    "dot": ("ėżĖĠİŻ", "ezEGIZ"),
    "ring": ("ůŮ", "uU"),
    "double": ("őűŐŰ", "ouOU"),
    "ogonek": ("ąęįųĄĘĮŲ", "aeiuAEIU"),
    "cedilla": ("şţŞŢ", "stST"),
    "comma": ("ķļņŗșțĶĻŅŖȘȚĢ", "klnrstKLNRSTG"),
}
# Letters whose mark is no simple addition
SPECIAL = {
    "ı": (0, "...#...x9"),
    "ď": (0, "....#.#x2 ....#..x2 .##.#.. #..##.. #...#..x5 #..##.. .##.#.."),
    "ť": (0, "......# ..#...# ..#.... ..#.... ######. ..#....x7 ...###."),
    "ľ": (0, "...#..# ...#..# ...#...x10"),
    "Ľ": (0, "#....#.x3 #......x9 #######"),
    "ģ": (1, "...##.. ..##... ....... .####.# #....#.x3 .####.. #...... .#####. #.....#x2 .#####."),
}

# The font's own edges: its dots are a little larger than their distance, so that they join up
WIDTH, LEFT, BASE, STEP, DOT = 500, 28, -28, 61.95, 73


def outline(below, art):
    """One outline around all dots. Dots that merely overlapped would come out bold at small sizes."""
    pen = TTGlyphPen(None)
    grid = rows(art)
    height = len(grid)
    dots = [(round(LEFT + x * STEP), round(BASE + (height - 1 - y - below) * STEP))
            for y, row in enumerate(grid) for x, c in enumerate(row) if c == "#"]
    xs = sorted({x + d for x, _ in dots for d in (0, DOT)})
    ys = sorted({y + d for _, y in dots for d in (0, DOT)})
    column, line = ({v: i for i, v in enumerate(vs)} for vs in (xs, ys))
    filled = {(i, j) for x, y in dots
              for i in range(column[x], column[x + DOT]) for j in range(line[y], line[y + DOT])}
    # Edges run clockwise around what is filled
    edges = {}
    for i, j in filled:
        for beside, start, end in (((i - 1, j), (i, j), (i, j + 1)), ((i, j + 1), (i, j + 1), (i + 1, j + 1)),
                                   ((i + 1, j), (i + 1, j + 1), (i + 1, j)), ((i, j - 1), (i + 1, j), (i, j))):
            if beside not in filled:
                edges.setdefault(start, []).append(end)
    while edges:
        start = min(edges)
        path, at = [], start
        while not path or at != start:
            path.append(at)
            ends = edges[at]
            came = (at[0] - path[-2][0], at[1] - path[-2][1]) if len(path) > 1 else (0, 1)
            # Where two dots touch at a corner, keep to the right and so to the same dot
            to = min(ends, key=lambda e: came[0] * (e[1] - at[1]) - came[1] * (e[0] - at[0]))
            ends.remove(to)
            if not ends:
                del edges[at]
            at = to
        corners = [p for q, p, r in zip(path[-1:] + path, path, path[1:] + path[:1])
                   if (p[0] - q[0]) * (r[1] - p[1]) != (p[1] - q[1]) * (r[0] - p[0])]
        pen.moveTo((xs[corners[0][0]], ys[corners[0][1]]))
        for i, j in corners[1:]:
            pen.lineTo((xs[i], ys[j]))
        pen.closePath()
    return pen.glyph()


def dots_of(source, size, grid):
    """Reads a letter off a font that is drawn on [grid] = (left, base, step), as rows 13 to -2."""
    face = ImageFont.truetype(source, size)
    ascent, _ = face.getmetrics()
    left, base, step = grid

    def read(letter, columns):
        picture = Image.new("L", (size * 2, size * 2))
        ImageDraw.Draw(picture).text((0, 0), letter, font=face, fill=255)
        return ["".join("#" if picture.getpixel((int(left + (x + 0.5) * step), int(ascent - base - (y + 0.5) * step))) > 99
                        else "." for x in range(columns)) for y in range(13, -3, -1)]
    return read


def squeezed(art, height):
    """Takes rows out of the longest straight stretches until the letter is [height] rows high."""
    art = list(art)
    while len(art) > height:
        runs, at = [], 0
        for _, run in groupby(art):
            length = len(list(run))
            runs.append((length, at))
            at += length
        art.pop(max(runs)[1])
    return art


def marked(read):
    """The letters of MARKED as rows 13 to -2."""
    out = {}
    for mark, (letters, bases) in MARKED.items():
        for letter, base in zip(letters, bases):
            if base == "ı":
                art = ["." * 7] * 5 + ["...#..."] * 9 + ["." * 7] * 2
            else:
                art = [row[:7] for row in read(base, 8)]
            if mark in ABOVE:
                body = art[:14]
                while body and "#" not in body[0]:
                    body.pop(0)
                body = squeezed(body, 11)
                top = ABOVE[mark].split()
                art = top + ["." * 7] * (11 - len(body)) + body + art[14:]
            else:
                art = art[:14] + BELOW[mark].split()
            out[letter] = " ".join(art)
    return out


def standard_set(codec, rows_of_it):
    """The characters of a national standard, which orders them in rows of 94."""
    out = []
    for row in rows_of_it:
        for cell in range(0xA1, 0xFF):
            try:
                out.append(bytes((row, cell)).decode(codec))
            except UnicodeDecodeError:
                pass
    return out


def main(source, unifont, target):
    font = TTFont(source)
    names = font.getBestCmap()
    new = {}
    order = font.getGlyphOrder()

    def add(letter, below, art, width):
        name = "px%04X" % ord(letter)
        glyph = outline(below, art)
        font["glyf"][name] = glyph
        glyph.recalcBounds(font["glyf"])
        font["hmtx"][name] = (width, glyph.xMin)
        font["vmtx"][name] = font["vmtx"][names[ord("H" if width == WIDTH else "天")]]
        new[ord(letter)] = name

    for letter, (below, art) in {**DRAWN, **SPECIAL}.items():
        assert all(len(row) == 7 for row in rows(art)), letter
        add(letter, below, art, WIDTH)
    for letter, art in marked(dots_of(source, 1000, (LEFT, BASE + (DOT - STEP) / 2, STEP))).items():
        assert all(len(row) == 7 for row in rows(art)), letter
        add(letter, 2, art, WIDTH)
    for letter, latin in SAME.items():
        new[ord(letter)] = names[ord(latin)]

    pictures = dict(line.strip().split(":") for line in open(unifont, encoding="ascii"))
    for letter in standard_set("euc_kr", range(0xB0, 0xC9)) + standard_set("gb2312", range(0xB0, 0xF8)):
        if ord(letter) not in names:
            lines = pictures["%04X" % ord(letter)]
            art = [bin(int(lines[i:i + 4], 16))[2:].zfill(16) for i in range(0, 64, 4)]
            add(letter, 2, " ".join(art).replace("1", "#").replace("0", "."), 2 * WIDTH)

    known = set(order)
    font.setGlyphOrder(order + [n for n in dict.fromkeys(new.values()) if n not in known])
    if not any(table.format == 12 for table in font["cmap"].tables):
        long = CmapSubtable.newSubtable(12)
        long.platformID, long.platEncID, long.language, long.cmap = 3, 10, 0, dict(names)
        font["cmap"].tables.append(long)
    for table in font["cmap"].tables:
        if table.isUnicode() and table.format != 14:
            # The short table cannot hold that many; whoever reads the long one, as Android does, has all
            table.cmap.update({c: n for c, n in new.items() if table.format == 12 or c < 0x3000})
    if "DSIG" in font:
        del font["DSIG"]
    font.save(target)


main(*sys.argv[1:])
