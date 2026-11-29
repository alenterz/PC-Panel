import io
import os
import shutil
import socket
import struct
import subprocess
import sys
import time

import mss
from PIL import Image

PORT = 7890
TARGET_SIZE = (1280, 752)
JPEG_QUALITY = 92
TARGET_FPS = 16.0
CREATE_NO_WINDOW = 0x08000000 if sys.platform == "win32" else 0


def find_adb():
    in_path = shutil.which("adb")
    if in_path:
        return in_path
    for p in (
        r"C:\platform-tools\adb.exe",
        os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk", "platform-tools", "adb.exe"),
    ):
        if os.path.isfile(p):
            return p
    return "adb"


ADB_BIN = find_adb()


def get_usb_serial():
    """Bağlı cihazlardan USB olanı (IP:port olmayanı) seçer."""
    try:
        out = subprocess.check_output(
            [ADB_BIN, "devices"],
            text=True,
            timeout=5,
            creationflags=CREATE_NO_WINDOW,
        )
        serials = []
        for line in out.splitlines()[1:]:
            parts = line.strip().split()
            if len(parts) >= 2 and parts[1] == "device":
                serials.append(parts[0])
        usb = [s for s in serials if ":" not in s]
        return usb[0] if usb else (serials[0] if serials else None)
    except Exception:
        return None


def setup_adb_forward(serial):
    subprocess.run(
        [ADB_BIN, "-s", serial, "forward", f"tcp:{PORT}", f"tcp:{PORT}"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        timeout=5,
        creationflags=CREATE_NO_WINDOW,
    )


def main():
    print("PC Panel - 2. Ekran Akisi Baslatiliyor...")
    print("Tablette '2. Ekran' butonuna basin. Durdurmak icin bu pencereyi kapatin.")

    frame_interval = 1.0 / TARGET_FPS

    with mss.mss() as sct:
        # 2. monitör varsa onu, yoksa ana monitörü yakala
        mon_idx = 2 if len(sct.monitors) > 2 else 1
        monitor = sct.monitors[mon_idx]
        print(f"Yakalanan ekran #{mon_idx}: {monitor['width']}x{monitor['height']}")

        while True:
            serial = get_usb_serial()
            if not serial:
                time.sleep(1.5)
                continue

            setup_adb_forward(serial)

            sock = None
            try:
                sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                sock.settimeout(3.0)
                sock.connect(("127.0.0.1", PORT))
                print(f"Tablete baglandi ({serial}). Akis aktif...")

                while True:
                    t0 = time.monotonic()
                    raw = sct.grab(monitor)
                    img = Image.frombytes("RGB", raw.size, raw.bgra, "raw", "BGRX")
                    img = img.resize(TARGET_SIZE, Image.Resampling.LANCZOS)

                    buf = io.BytesIO()
                    img.save(buf, format="JPEG", quality=JPEG_QUALITY, subsampling=0)
                    data = buf.getvalue()

                    sock.sendall(struct.pack(">I", len(data)) + data)

                    dt = time.monotonic() - t0
                    if dt < frame_interval:
                        time.sleep(frame_interval - dt)
            except Exception:
                time.sleep(1.0)
            finally:
                if sock is not None:
                    try:
                        sock.close()
                    except Exception:
                        pass


if __name__ == "__main__":
    main()
