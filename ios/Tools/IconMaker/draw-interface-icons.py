"""Render original brass interface artwork with librsvg (rsvg-convert)."""
import json
from pathlib import Path
import subprocess

catalog = Path(__file__).resolve().parents[2] / "Resources/Assets.xcassets/BrassIcons"

# Paths use a 64-point artboard. Solid silhouettes and open engravings are
# separate so the metal edge can follow both without closing the engravings.
star = "M32 6 39 23 57 25 43 38 47 56 32 47 17 56 21 38 7 25 25 23Z"
lock = "M14 29H50V54L46 58H18L14 54Z"
arch = "M21 29V20C21 4 43 4 43 20V29"
camera = "M8 21H19L23 15H39L44 21H56V49H8Z"
circle = "M41 34A9 9 0 1 1 23 34 9 9 0 1 1 41 34Z"
person = "M29 20A8 8 0 1 1 13 20 8 8 0 1 1 29 20ZM5 49Q5 32 21 32Q37 32 37 49Z"
page = "M22 17H44L52 25V55H22Z"
check = "M14 33 26 45 51 18"
square = "M10 10H54V54H10Z"
icons = {
    "ellipsis": ("M15 32a5 5 0 1 1-10 0 5 5 0 1 1 10 0ZM37 32a5 5 0 1 1-10 0 5 5 0 1 1 10 0ZM59 32a5 5 0 1 1-10 0 5 5 0 1 1 10 0Z", ""),
    "globe": ("M34 6A22 22 0 1 1 34 50 22 22 0 1 1 34 6Z", "M34 7C19 16 19 41 34 49 48 41 48 16 34 7ZM13 26H55M13 14Q0 39 22 51Q37 59 51 49M28 54V58M19 59H40"),
    "lock": (lock, arch + "M32 39V46"),
    "lock.fill": (lock, arch + "M32 39V46"),
    "cpu": ("M15 15H49V49H15Z", "M23 23H41V41H23ZM21 6V13M32 6V13M43 6V13M21 51V58M32 51V58M43 51V58M6 21H13M6 32H13M6 43H13M51 21H58M51 32H58M51 43H58"),
    "xmark": ("", "M15 15 49 49M49 15 15 49"),
    "checkmark": ("", check),
    "square": ("", square),
    "checkmark.square.fill": (square, "M18 31 28 41 47 21"),
    "checkmark.seal.fill": ("M32 5 40 11 50 12 52 22 59 31 53 40 51 50 41 52 32 59 23 53 13 51 11 41 5 32 11 23 13 13 23 11Z", "M20 32 28 40 45 22"),
    "star": ("", star),
    "star.fill": (star, ""),
    "person.2.fill": ("M53 21A7 7 0 1 1 39 21 7 7 0 1 1 53 21ZM40 48Q40 37 34 33Q53 25 59 48Z" + person, ""),
    "person.crop.circle.fill": ("M39 23A7 7 0 1 1 25 23 7 7 0 1 1 39 23ZM16 46Q18 34 32 34Q46 34 48 46Q32 59 16 46Z", "M57 32A25 25 0 1 1 7 32 25 25 0 1 1 57 32Z"),
    "gamecontroller.fill": ("M9 24Q11 14 21 15L28 18H36L43 15Q53 14 55 24L60 44Q61 51 55 51Q51 52 43 41H21Q13 52 9 51Q3 51 4 44Z", "M14 28H26M20 22V34M41 30H42M48 24H49"),
    "person.badge.plus": (person, "M37 37H58M47 27V48"),
    "person.badge.minus": (person, "M37 37H58"),
    "envelope": ("M6 15H58V49H6Z", "M8 18 32 36 56 18M8 47 23 33M56 47 41 33"),
    "paperplane.fill": ("M6 26 58 7 43 57 30 39 19 48 18 33Z", "M18 33 53 12 30 39"),
    "doc.on.doc": ("M12 8H36V15H20V45H12Z" + page, "M43 18V26H51M28 34H44M28 42H44"),
    "doc.on.clipboard": ("M13 12H49V56H13ZM23 8H40V17H23Z", "M21 27H41M21 35H41M21 43H36"),
    "tray.and.arrow.down.fill": ("M6 39 14 28H21L16 38H24L28 43H37L41 38H49L44 28H51L58 39V53H6Z", "M32 7V31M23 23 32 32 41 23"),
    "camera.fill": (camera, circle),
    "camera.viewfinder": ("M17 24H24L27 20H37L40 24H47V43H17Z", "M26 32A6 6 0 1 0 38 32 6 6 0 1 0 26 32ZM7 19V8H19M45 8H57V19M57 45V56H45M19 56H7V45"),
    "photo.on.rectangle": ("M8 9H44V15H16V44H8ZM20 19H57V52H20Z", "M22 46 31 36 37 41 44 31 55 44M32 27H33"),
    "square.and.arrow.up": ("", "M21 26H11V55H53V26H43M32 40V7M22 17 32 7 42 17"),
    "arrow.turn.down.right": ("", "M13 9V29Q13 42 27 42H52M40 30 53 42 40 54"),
    "clock.arrow.circlepath": ("", "M12 26A22 22 0 1 1 13 43M7 17 11 29 23 23M34 17V32L43 38"),
    "eraser": ("M8 36 37 7 57 27 28 56H23Z", "M21 23 41 43M32 56H56"),
    "giftcard": ("M6 19H58V52H6Z", "M7 30H57M25 20V51M25 20Q6 17 13 9Q19 4 25 20Q33 4 39 10Q44 18 25 20"),
}

for name, (solid, stroke) in icons.items():
    svg = f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" width="256" height="256">
<defs>
  <linearGradient id="face" x2=".7" y2="1" gradientUnits="objectBoundingBox">
    <stop stop-color="#ffe8a3"/><stop offset=".30" stop-color="#cb8e38"/><stop offset=".49" stop-color="#9c6122"/><stop offset=".64" stop-color="#f4ce77"/><stop offset="1" stop-color="#874918"/>
  </linearGradient>
  <linearGradient id="rim" x1="10" y1="5" x2="35" y2="58" gradientUnits="userSpaceOnUse">
    <stop stop-color="#fff3c2"/><stop offset=".44" stop-color="#eeb359"/><stop offset=".56" stop-color="#a76926"/><stop offset=".78" stop-color="#ffdf91"/><stop offset="1" stop-color="#b5772f"/>
  </linearGradient>
</defs>
<g stroke-linecap="round" stroke-linejoin="round">
  <path d="{solid}" transform="translate(0 1.5)" fill="#563115" stroke="#543015" stroke-width="3"/>
  <path d="{solid}" fill="url(#face)" stroke="url(#rim)" stroke-width="1.6"/>
  <path d="{stroke}" transform="translate(0 1)" fill="none" stroke="#613816" stroke-width="5"/>
  <path d="{stroke}" fill="none" stroke="url(#rim)" stroke-width="3.9"/>
</g></svg>'''
    folder = catalog / f"{name}.imageset"
    folder.mkdir(exist_ok=True)
    subprocess.run(["rsvg-convert", "-o", str(folder / f"{name}.png")], input=svg.encode(), check=True)
    metadata = json.loads((catalog / "chess.imageset/Contents.json").read_text())
    metadata["images"][0]["filename"] = f"{name}.png"
    (folder / "Contents.json").write_text(json.dumps(metadata, indent=2) + "\n")
