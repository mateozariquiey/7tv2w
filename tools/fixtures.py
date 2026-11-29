"""Genera las imágenes de prueba de app/src/test/resources.

    uv run --no-project --with pillow tools/fixtures.py

La animación se monta a mano, sin el codificador de animaciones de Pillow, para decidir la
posición de cada fotograma y cómo se mezcla, que es justo lo que comprueban los tests:

  Lienzo de 64×48, transparente.
  F0  40 ms  lienzo entero: una banda azul arriba (y de 0 a 15).
  F1   5 ms  en (8,8), con mezcla: mitad izquierda roja, mitad derecha transparente.
  F2  60 ms  en (32,8), sin mezcla y pidiendo que se borre al acabar: la misma imagen.
  F3  80 ms  en (0,32), con mezcla: la misma imagen, pero comprimida con pérdida (ALPH + VP8).
"""
import io
import struct
from pathlib import Path

from PIL import Image

OUT = Path(__file__).parent.parent / "app/src/test/resources"


def chunks(data):
    pos = 12
    while pos + 8 <= len(data):
        tag, size = data[pos:pos + 4], struct.unpack("<I", data[pos + 4:pos + 8])[0]
        yield tag, data[pos + 8:pos + 8 + size]
        pos += 8 + size + size % 2


def chunk(tag, payload):
    return tag + struct.pack("<I", len(payload)) + payload + b"\0" * (len(payload) % 2)


def u24(n):
    return struct.pack("<I", n)[:3]


def still(image, **options):
    data = io.BytesIO()
    image.save(data, "WEBP", **options)
    return b"".join(chunk(t, p) for t, p in chunks(data.getvalue()) if t in (b"ALPH", b"VP8 ", b"VP8L"))


def frame(x, y, image, duration, blend, dispose, **options):
    flags = (0 if blend else 2) | (1 if dispose else 0)
    header = u24(x // 2) + u24(y // 2) + u24(image.width - 1) + u24(image.height - 1) + u24(duration) + bytes([flags])
    return chunk(b"ANMF", header + still(image, **options))


band = Image.new("RGBA", (64, 48), (0, 0, 0, 0))
band.paste((0, 0, 255, 255), (0, 0, 64, 16))
half = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
half.paste((255, 0, 0, 255), (0, 0, 8, 16))

body = chunk(b"VP8X", bytes([0x12, 0, 0, 0]) + u24(63) + u24(47))
body += chunk(b"ANIM", bytes(6))
body += frame(0, 0, band, 40, blend=True, dispose=False, lossless=True)
body += frame(8, 8, half, 5, blend=True, dispose=False, lossless=True)
body += frame(32, 8, half, 60, blend=False, dispose=True, lossless=True)
body += frame(0, 32, half, 80, blend=True, dispose=False, quality=100)
(OUT / "animation.webp").write_bytes(b"RIFF" + struct.pack("<I", len(body) + 4) + b"WEBP" + body)

# Imagen fija de 40×20: verde opaco con un borde transparente de 4 px.
fixed = Image.new("RGBA", (40, 20), (0, 0, 0, 0))
fixed.paste((0, 200, 0, 255), (4, 4, 36, 16))
fixed.save(OUT / "static.webp", lossless=True)

# Comprobación: Pillow, que usa libwebp, tiene que leer la animación montada a mano.
check = Image.open(OUT / "animation.webp")
assert (check.size, check.n_frames) == ((64, 48), 4), (check.size, check.n_frames)
check.seek(3)
final = check.convert("RGBA")
assert final.getpixel((10, 10))[3] == 255 and final.getpixel((34, 10))[3] == 0, "composición inesperada"
print("ok:", [p.name for p in OUT.iterdir()])
