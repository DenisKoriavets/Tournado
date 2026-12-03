"""Render a CS2-style end-of-match scoreboard for the presentation dataset (Kyiv Wolves 13:9 Dnipro Rockets)."""
import sys

from PIL import Image, ImageDraw, ImageFont

W, H = 1280, 720
img = Image.new("RGB", (W, H), (38, 41, 46))
d = ImageDraw.Draw(img)


def font(size):
    return ImageFont.load_default(size=size)


d.rectangle([80, 40, W - 80, H - 40], fill=(24, 26, 30), outline=(70, 74, 80), width=2)
d.text((110, 60), "Competitive  |  Mirage", font=font(26), fill=(220, 220, 220))
d.text((W - 330, 64), "MATCH COMPLETE", font=font(22), fill=(180, 200, 120))

cols = ["K", "A", "D", "ADR", "MVP", "SCORE"]
col_x = [700, 770, 840, 920, 1010, 1090]
for x, c in zip(col_x, cols):
    d.text((x, 115), c, font=font(20), fill=(150, 150, 150))

teams = [
    ("COUNTER-TERRORISTS", "Kyiv Wolves", 13, (93, 150, 214),
     [("wolfie", 24, 5, 14, 98, 5, 61), ("grey_fang", 19, 7, 15, 85, 3, 52),
      ("howl", 16, 4, 16, 77, 2, 44), ("alpha_kyiv", 14, 9, 17, 71, 2, 41),
      ("moonrise", 11, 6, 18, 60, 1, 33)]),
    ("TERRORISTS", "Dnipro Rockets", 9, (222, 155, 53),
     [("rocketman", 21, 4, 17, 92, 4, 55), ("liftoff", 17, 6, 18, 80, 2, 46),
      ("nozzle", 15, 5, 18, 74, 2, 40), ("orbit_dp", 12, 8, 19, 63, 1, 35),
      (sys.argv[2] if len(sys.argv) > 2 else "apogee", 9, 7, 20, 52, 0, 26)]),
]

y = 150
for side, name, score, color, players in teams:
    d.text((120, y + 20), str(score), font=font(96), fill=color)
    d.text((120, y + 130), side, font=font(18), fill=color)
    d.text((120, y + 155), name, font=font(22), fill=(230, 230, 230))
    row_y = y
    for p in players:
        d.rectangle([380, row_y, W - 100, row_y + 44], fill=(44, 48, 54))
        d.text((400, row_y + 10), p[0], font=font(24), fill=(240, 240, 240))
        for x, v in zip(col_x, p[1:]):
            d.text((x, row_y + 10), str(v), font=font(22), fill=(210, 210, 210))
        row_y += 50
    y += 270

img.save(sys.argv[1])

