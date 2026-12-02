import atexit
import ctypes
import ctypes.wintypes as wt
import json
import os
import shutil
import signal
import socket
import subprocess
import sys
import tempfile
import threading
import time
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import psutil

try:
    import comtypes
    from ctypes import POINTER, cast
    from comtypes import CLSCTX_ALL
    from pycaw.pycaw import (
        AudioUtilities,
        DEVICE_STATE,
        EDataFlow,
        ERole,
        IAudioEndpointVolume,
        IAudioMeterInformation,
    )
    PYCAW_AVAILABLE = True
except Exception:
    PYCAW_AVAILABLE = False

try:
    from winrt.windows.media.control import (
        GlobalSystemMediaTransportControlsSessionManager as _SMTC,
        GlobalSystemMediaTransportControlsSessionPlaybackStatus as _SMTCStatus,
    )
    WINRT_MEDIA_AVAILABLE = True
except Exception:
    WINRT_MEDIA_AVAILABLE = False

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
NIRCMD_BIN = os.path.join(SCRIPT_DIR, "nircmd.exe")
APPS_FILE = os.path.join(SCRIPT_DIR, "apps.json")
LAST_CMD_FILE = os.path.join(SCRIPT_DIR, "last_cmd_id.txt")

REMOTE_DIR = "/sdcard/pcpanel"
REMOTE_ICONS_DIR = "/sdcard/pcpanel/icons"
REMOTE_TMP = "/sdcard/pcpanel/data.json.tmp"
REMOTE_FILE = "/sdcard/pcpanel/data.json"
REMOTE_CMD_FILE = "/sdcard/pcpanel/cmd.json"

INTERVAL_SEC = 1.0
AUDIO_SCAN_INTERVAL_SEC = 5.0

# Windows'ta arka planda çalışırken her alt işlemde cmd penceresi açılmasını önler
CREATE_NO_WINDOW = 0x08000000 if sys.platform == "win32" else 0


def find_executable(name, extra_candidates):
    """PATH veya verilen aday yollardan çalıştırılabilir dosyayı bulur."""
    in_path = shutil.which(name)
    if in_path:
        return in_path
    for path in extra_candidates:
        if path and os.path.isfile(path):
            return path
    return name


ADB_BIN = find_executable(
    "adb",
    [
        r"C:\platform-tools\adb.exe",
        os.path.join(
            os.environ.get("LOCALAPPDATA", ""),
            "Android",
            "Sdk",
            "platform-tools",
            "adb.exe",
        ),
        r"C:\adb\adb.exe",
    ],
)

NVIDIA_SMI_BIN = find_executable(
    "nvidia-smi",
    [
        r"C:\Windows\System32\nvidia-smi.exe",
        r"C:\Program Files\NVIDIA Corporation\NVSMI\nvidia-smi.exe",
    ],
)

_last_net_io = None
_last_net_time = None
_stop_requested = False
_off_sent = False
_power_off_sent = False
_console_handler_ref = None
_wndproc_ref = None

# Ses cihazı önbelleği ve komut durumu
_audio_switch_enabled = False
_last_audio_scan = 0.0
_cached_devices = []        # [{"id": ..., "name": ...}, ...]
_cached_nircmd_names = {}   # {id: orijinal_friendly_name}
_cached_active_id = ""
_cached_volume = 0
_cached_muted = False
def _load_last_cmd_id():
    try:
        with open(LAST_CMD_FILE, "r", encoding="utf-8") as f:
            raw = f.read().strip()
            return json.loads(raw) if raw else None
    except Exception:
        return None


def _save_last_cmd_id(cmd_id):
    try:
        with open(LAST_CMD_FILE, "w", encoding="utf-8") as f:
            f.write(json.dumps(cmd_id))
    except Exception:
        pass


_last_cmd_id = _load_last_cmd_id()
_active_serial = None
_screen_proc = None

# Uygulama başlatıcı önbelleği
_apps_mtime = 0.0
_cached_apps_public = []    # [{"id": ..., "name": ..., "category": ...}, ...]
_cached_apps_paths = {}     # {id: path}
_icons_synced_for_serial = None


def _extract_icon_png(target_path, out_png, size=64):
    """Windows kısayol/exe/url dosyasından 64x64 şeffaf PNG simge çıkarır."""
    try:
        from PIL import Image

        class SHFILEINFOW(ctypes.Structure):
            _fields_ = [
                ("hIcon", wt.HICON),
                ("iIcon", ctypes.c_int),
                ("dwAttributes", wt.DWORD),
                ("szDisplayName", wt.WCHAR * 260),
                ("szTypeName", wt.WCHAR * 80),
            ]

        class BITMAPINFOHEADER(ctypes.Structure):
            _fields_ = [
                ("biSize", wt.DWORD),
                ("biWidth", wt.LONG),
                ("biHeight", wt.LONG),
                ("biPlanes", wt.WORD),
                ("biBitCount", wt.WORD),
                ("biCompression", wt.DWORD),
                ("biSizeImage", wt.DWORD),
                ("biXPelsPerMeter", wt.LONG),
                ("biYPelsPerMeter", wt.LONG),
                ("biClrUsed", wt.DWORD),
                ("biClrImportant", wt.DWORD),
            ]

        shfi = SHFILEINFOW()
        res = ctypes.windll.shell32.SHGetFileInfoW(
            target_path, 0, ctypes.byref(shfi), ctypes.sizeof(shfi), 0x100
        )
        if not res or not shfi.hIcon:
            return False

        hicon = shfi.hIcon
        user32 = ctypes.windll.user32
        gdi32 = ctypes.windll.gdi32
        hdc_screen = user32.GetDC(0)
        hdc_mem = gdi32.CreateCompatibleDC(hdc_screen)

        bmi = BITMAPINFOHEADER()
        bmi.biSize = ctypes.sizeof(BITMAPINFOHEADER)
        bmi.biWidth = size
        bmi.biHeight = -size  # Top-down DIB
        bmi.biPlanes = 1
        bmi.biBitCount = 32
        bmi.biCompression = 0  # BI_RGB

        bits = ctypes.c_void_p()
        hbmp = gdi32.CreateDIBSection(hdc_mem, ctypes.byref(bmi), 0, ctypes.byref(bits), None, 0)
        old_bmp = gdi32.SelectObject(hdc_mem, hbmp)
        try:
            user32.DrawIconEx(hdc_mem, 0, 0, hicon, size, size, 0, None, 0x0003)  # DI_NORMAL
            raw = ctypes.string_at(bits.value, size * size * 4)
            img = Image.frombuffer("RGBA", (size, size), raw, "raw", "BGRA", 0, 1).copy()
            img.save(out_png, format="PNG")
            return True
        finally:
            gdi32.SelectObject(hdc_mem, old_bmp)
            gdi32.DeleteObject(hbmp)
            gdi32.DeleteDC(hdc_mem)
            user32.ReleaseDC(0, hdc_screen)
            user32.DestroyIcon(hicon)
    except Exception:
        return False


def sync_app_icons(force=False):
    """apps.json içindeki uygulamaların PNG simgelerini tablete (/sdcard/pcpanel/icons/) bir kez gönderir."""
    global _icons_synced_for_serial
    if not _active_serial or not _cached_apps_paths:
        return
    if not force and _icons_synced_for_serial == _active_serial:
        return

    icon_dir = os.path.join(tempfile.gettempdir(), "pcpanel_icons")
    os.makedirs(icon_dir, exist_ok=True)
    run_adb(["shell", "mkdir", "-p", REMOTE_ICONS_DIR], timeout=5)

    for app_id, path in _cached_apps_paths.items():
        local_png = os.path.join(icon_dir, f"{app_id}.png")
        if _extract_icon_png(path, local_png):
            run_adb(["push", local_png, f"{REMOTE_ICONS_DIR}/{app_id}.png"], timeout=5)

    _icons_synced_for_serial = _active_serial


def _is_valid_app_target(path):
    """Dosya yolu, URL veya shell:AppsFolder hedefinin geçerli olup olmadığını kontrol eder."""
    low = path.lower()
    if low.startswith(("http://", "https://", "shell:")):
        return True
    return os.path.exists(path)


def _auto_generate_apps_json():
    """İlk kurulumda apps.json yoksa PC'deki yaygın uygulamaları tarayıp oluşturur."""
    candidates = [
        ("chrome", "Google Chrome", "app", r"C:\Program Files\Google\Chrome\Application\chrome.exe"),
        ("edge", "Microsoft Edge", "app", r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"),
        ("youtube", "YouTube", "app", "https://www.youtube.com"),
        ("steam", "Steam", "game", r"C:\Program Files (x86)\Steam\steam.exe"),
        ("epic", "Epic Games", "game", r"C:\Program Files (x86)\Epic Games\Launcher\Portal\Binaries\Win64\EpicGamesLauncher.exe"),
        ("vlc", "VLC Media Player", "app", r"C:\Program Files\VideoLAN\VLC\vlc.exe"),
        ("spotify", "Spotify", "app", r"shell:AppsFolder\SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify"),
        ("discord", "Discord", "app", "https://discord.com/app"),
    ]
    found = []
    for app_id, name, cat, path in candidates:
        if _is_valid_app_target(path):
            found.append({"id": app_id, "name": name, "category": cat, "path": path})

    # Başlat menüsünden ek .lnk kısayolları tara (en fazla toplam 16 öğe)
    start_dirs = [
        os.path.join(os.environ.get("APPDATA", ""), r"Microsoft\Windows\Start Menu\Programs"),
        os.path.join(os.environ.get("ProgramData", ""), r"Microsoft\Windows\Start Menu\Programs"),
    ]
    seen_names = {x["name"].lower() for x in found}
    skip_words = ("uninstall", "kaldır", "readme", "help", "yardım", "update", "setup")
    for sdir in start_dirs:
        if not sdir or not os.path.isdir(sdir):
            continue
        for root, _, files in os.walk(sdir):
            for fn in files:
                if not fn.lower().endswith(".lnk"):
                    continue
                base = os.path.splitext(fn)[0].strip()
                low = base.lower()
                if not base or low in seen_names or any(w in low for w in skip_words):
                    continue
                seen_names.add(low)
                safe_id = "".join(c if c.isalnum() else "_" for c in low).strip("_")[:24] or f"app_{len(found)}"
                found.append({"id": safe_id, "name": base, "category": "app", "path": os.path.join(root, fn)})
                if len(found) >= 16:
                    break
            if len(found) >= 16:
                break
        if len(found) >= 16:
            break

    try:
        with open(APPS_FILE, "w", encoding="utf-8") as f:
            json.dump(found, f, ensure_ascii=False, indent=2)
    except Exception:
        pass


_icon_extract_attempted = set()


def _preextract_icons_async(paths_dict):
    """Uygulama ikonlarını arka planda önbelleğe çıkarır (HTTP isteğini bekletmez)."""
    def _worker():
        tmp_dir = os.path.join(tempfile.gettempdir(), "pcpanel_icons")
        os.makedirs(tmp_dir, exist_ok=True)
        for app_id, path in list(paths_dict.items()):
            if path.lower().startswith(("http://", "https://")):
                _icon_extract_attempted.add(app_id)
                continue
            out_png = os.path.join(tmp_dir, f"{app_id}.png")
            if not os.path.isfile(out_png) and app_id not in _icon_extract_attempted:
                _icon_extract_attempted.add(app_id)
                _extract_icon_png(path, out_png)
    threading.Thread(target=_worker, daemon=True).start()


def load_apps_config():
    """apps.json dosyasını yalnızca değiştiğinde okuyup önbelleğe alır."""
    global _apps_mtime, _cached_apps_public, _cached_apps_paths
    if not os.path.isfile(APPS_FILE):
        _auto_generate_apps_json()
    if not os.path.isfile(APPS_FILE):
        _cached_apps_public = []
        _cached_apps_paths = {}
        return
    try:
        mtime = os.path.getmtime(APPS_FILE)
        if mtime == _apps_mtime and _cached_apps_public:
            return
        with open(APPS_FILE, "r", encoding="utf-8") as f:
            raw_data = json.load(f)
        if isinstance(raw_data, dict):
            raw_list = raw_data.get("apps", [])
        elif isinstance(raw_data, list):
            raw_list = raw_data
        else:
            return
        pub = []
        paths = {}
        for item in raw_list:
            if not isinstance(item, dict):
                continue
            app_id = str(item.get("id", "")).strip()
            name = str(item.get("name", "")).strip()
            path = str(item.get("path", "")).strip()
            cat = str(item.get("category", "app")).strip() or "app"
            if app_id and name and path and _is_valid_app_target(path):
                pub.append({"id": app_id, "name": name, "category": cat})
                paths[app_id] = path
        _cached_apps_public = pub
        _cached_apps_paths = paths
        _apps_mtime = mtime
        _preextract_icons_async(paths)
        sync_app_icons(force=True)
    except Exception:
        pass


SHORTCUTS_CONFIG = [
    {"id": "terminal", "label": "Terminal", "icon": "⌨️", "color": "#4b5563", "cmd": "wt.exe"},
    {"id": "explorer", "label": "Dosyalar", "icon": "📁", "color": "#e5b84b", "cmd": "explorer.exe"},
    {"id": "vscode", "label": "VS Code", "icon": "📝", "color": "#2f80ed", "cmd": r"shell:AppsFolder\Microsoft.VisualStudioCode"},
    {"id": "shutdown", "label": "PC'yi Kapat", "icon": "⏻", "color": "#ef4444", "cmd": "builtin:shutdown"},
    {"id": "browser", "label": "Tarayıcı", "icon": "🌐", "color": "#0ea5e9", "cmd": "https://github.com"},
    {"id": "spotify", "label": "Spotify", "icon": "🎧", "color": "#1db954", "cmd": r"shell:AppsFolder\SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify"},
    {"id": "calc", "label": "Hesap Makinesi", "icon": "🧮", "color": "#64748b", "cmd": "calc.exe"},
    {"id": "settings", "label": "Ayarlar", "icon": "⚙️", "color": "#94a3b8", "cmd": "ms-settings:"},
    {"id": "snip", "label": "Ekran Alıntısı", "icon": "✂️", "color": "#14b8a6", "cmd": "ms-screenclip:"},
    {"id": "taskmgr", "label": "Görev Yöneticisi", "icon": "📊", "color": "#22c55e", "cmd": "taskmgr.exe"},
    {"id": "mute", "label": "Sesi Kapat", "icon": "🔇", "color": "#f59e0b", "cmd": "builtin:mute"},
    {"id": "monitoroff", "label": "Ekranı Kapat", "icon": "🌙", "color": "#6366f1", "cmd": "builtin:monitor-off"},
    {"id": "lock", "label": "Kilitle", "icon": "🔒", "color": "#ef4444", "cmd": "builtin:lock"},
]
_SHORTCUTS_PUBLIC = [
    {"id": s["id"], "label": s["label"], "icon": s["icon"], "color": s["color"]}
    for s in SHORTCUTS_CONFIG
]
_SHORTCUTS_BY_ID = {s["id"]: s for s in SHORTCUTS_CONFIG}


def run_shortcut(shortcut_id):
    """3. sayfadaki kısayol komutunu Windows'ta çalıştırır."""
    item = _SHORTCUTS_BY_ID.get(shortcut_id)
    if not item:
        return False
    cmd = item.get("cmd", "")
    try:
        if cmd == "builtin:mute":
            return set_system_mute(not _cached_muted)
        if cmd == "builtin:lock":
            ctypes.windll.user32.LockWorkStation()
            return True
        if cmd == "builtin:monitor-off":
            ctypes.windll.user32.SendMessageW(0xFFFF, 0x0112, 0xF170, 2)
            return True
        if cmd == "builtin:shutdown":
            run_adb(["shell", "rm", "-f", REMOTE_CMD_FILE], timeout=2)
            power_off_tablet()
            subprocess.Popen(
                ["shutdown", "/s", "/t", "0"],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                creationflags=CREATE_NO_WINDOW,
            )
            return True
        try:
            os.startfile(cmd)
            return True
        except Exception:
            subprocess.Popen(
                cmd,
                shell=True,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                creationflags=CREATE_NO_WINDOW,
            )
            return True
    except Exception:
        return False


def launch_registered_app(app_id):
    """Yalnızca apps.json içinde tanımlı olan bir uygulama/oyun kısayolunu başlatır."""
    target = _cached_apps_paths.get(app_id)
    if not target or not _is_valid_app_target(target):
        return False
    try:
        os.startfile(target)
        return True
    except Exception:
        return False


class _DISPLAY_DEVICE(ctypes.Structure):
    _fields_ = [
        ("cb", wt.DWORD),
        ("DeviceName", wt.WCHAR * 32),
        ("DeviceString", wt.WCHAR * 128),
        ("StateFlags", wt.DWORD),
        ("DeviceID", wt.WCHAR * 128),
        ("DeviceKey", wt.WCHAR * 128),
    ]


def get_display_target():
    """Aktif Windows ekran çıkışını ('pc', 'tv' veya 'both') döner."""
    try:
        user32 = ctypes.windll.user32
        attached = []
        i = 0
        while True:
            dd = _DISPLAY_DEVICE()
            dd.cb = ctypes.sizeof(dd)
            if not user32.EnumDisplayDevicesW(None, i, ctypes.byref(dd), 0):
                break
            if dd.StateFlags & 1:  # ATTACHED_TO_DESKTOP
                mon = _DISPLAY_DEVICE()
                mon.cb = ctypes.sizeof(mon)
                user32.EnumDisplayDevicesW(dd.DeviceName, 0, ctypes.byref(mon), 0)
                dev_id = (mon.DeviceID or "").upper()
                dev_str = (mon.DeviceString or "").upper()
                is_tv = ("GSM0001" in dev_id) or ("TV" in dev_str)
                attached.append((dd.DeviceName, is_tv))
            i += 1
        if len(attached) >= 2:
            return "both"
        if len(attached) == 1:
            _, is_tv = attached[0]
            return "tv" if is_tv else "pc"
    except Exception:
        pass
    return ""


def switch_display_target(target):
    """Windows ekran çıkışını PC monitörüne (/internal) veya TV'ye (/external) geçirir."""
    flag = "/external" if target == "tv" else "/internal"
    exe = os.path.join(os.environ.get("WINDIR", r"C:\Windows"), "System32", "DisplaySwitch.exe")
    if not os.path.isfile(exe):
        exe = "DisplaySwitch.exe"
    try:
        subprocess.Popen(
            [exe, flag],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            creationflags=CREATE_NO_WINDOW,
        )
    except Exception:
        pass


def run_adb(args, timeout=10, use_serial=True):
    """ADB komutunu pencere açmadan çalıştırır ve (başarılı_mı, çıktı) döner."""
    try:
        cmd = [ADB_BIN]
        if use_serial and _active_serial:
            cmd.extend(["-s", _active_serial])
        cmd.extend(args)
        proc = subprocess.run(
            cmd,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=timeout,
            creationflags=CREATE_NO_WINDOW,
        )
        return proc.returncode == 0, proc.stdout.strip()
    except (subprocess.SubprocessError, OSError):
        return False, ""


def is_device_connected():
    """adb devices çıktısından bağlı cihazı seçer (birden fazla cihazda USB'yi önceliklendirir)."""
    global _active_serial
    ok, out = run_adb(["devices"], timeout=10, use_serial=False)
    if not ok or not out:
        _active_serial = None
        return False

    serials = []
    for line in out.splitlines()[1:]:
        parts = line.strip().split()
        if len(parts) >= 2 and parts[1] == "device":
            serials.append(parts[0])

    if not serials:
        _active_serial = None
        return False

    # Önce USB bağlantılı cihazı (IP:port olmayanı) tercih et
    usb_serials = [s for s in serials if ":" not in s]
    _active_serial = usb_serials[0] if usb_serials else serials[0]
    return True


def ensure_remote_dir():
    """Tablette /sdcard/pcpanel klasörünün var olduğundan emin olur."""
    ok, _ = run_adb(["shell", "mkdir", "-p", REMOTE_DIR], timeout=10)
    return ok


def init_audio_subsystem():
    """COM ve ses cihazı değiştirme alt sistemini başlangıçta hazırlar."""
    global _audio_switch_enabled
    if PYCAW_AVAILABLE:
        try:
            comtypes.CoInitialize()
        except Exception:
            try:
                comtypes.CoInitializeEx(comtypes.COINIT_MULTITHREADED)
            except Exception:
                pass
        _audio_switch_enabled = True
    elif os.path.isfile(NIRCMD_BIN):
        _audio_switch_enabled = True
    else:
        _audio_switch_enabled = False


def refresh_audio_devices(force=False):
    """
    pycaw / IMMDeviceEnumerator ile etkin çıkış (render) cihazlarını ve varsayılan cihazı okur.
    force=False ise yalnızca AUDIO_SCAN_INTERVAL_SEC (5 sn) dolduğunda yeniden tarar.
    """
    global _last_audio_scan, _cached_devices, _cached_nircmd_names
    global _cached_active_id, _cached_volume, _cached_muted

    if not PYCAW_AVAILABLE:
        return

    now_mono = time.monotonic()
    if not force and (now_mono - _last_audio_scan) < AUDIO_SCAN_INTERVAL_SEC:
        return
    _last_audio_scan = now_mono

    try:
        enumerator = AudioUtilities.GetDeviceEnumerator()
        collection = enumerator.EnumAudioEndpoints(
            EDataFlow.eRender.value, DEVICE_STATE.ACTIVE.value
        )
        count = collection.GetCount()

        devices = []
        nircmd_map = {}
        name_counts = {}

        for i in range(count):
            dev = collection.Item(i)
            dev_id = dev.GetId()
            wrapped = AudioUtilities.CreateDevice(dev)
            raw_name = (wrapped.FriendlyName or "Ses Cihazı").strip()

            # Aynı isimde birden fazla cihaz varsa sonuna (2), (3) ekle
            seen = name_counts.get(raw_name, 0) + 1
            name_counts[raw_name] = seen
            display_name = raw_name if seen == 1 else f"{raw_name} ({seen})"

            devices.append({"id": dev_id, "name": display_name})
            nircmd_map[dev_id] = raw_name

        active_id = ""
        vol_pct = _cached_volume
        is_muted = _cached_muted
        try:
            default_dev = enumerator.GetDefaultAudioEndpoint(
                EDataFlow.eRender.value, ERole.eMultimedia.value
            )
            active_id = default_dev.GetId()

            # Aktif cihazın ses seviyesi ve mute durumunu oku
            iface = default_dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            volume_ctrl = cast(iface, POINTER(IAudioEndpointVolume))
            vol_pct = int(round(volume_ctrl.GetMasterVolumeLevelScalar() * 100.0))
            is_muted = bool(volume_ctrl.GetMute())
        except Exception:
            pass

        _cached_devices = devices
        _cached_nircmd_names = nircmd_map
        _cached_active_id = active_id
        _cached_volume = max(0, min(100, vol_pct))
        _cached_muted = is_muted
    except Exception:
        pass


def refresh_active_volume_only():
    """Aktif ses cihazının güncel ses seviyesi ve mute durumunu hızlıca okur (her döngüde)."""
    global _cached_volume, _cached_muted
    if not PYCAW_AVAILABLE:
        return
    try:
        enumerator = AudioUtilities.GetDeviceEnumerator()
        default_dev = enumerator.GetDefaultAudioEndpoint(
            EDataFlow.eRender.value, ERole.eMultimedia.value
        )
        iface = default_dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
        volume_ctrl = cast(iface, POINTER(IAudioEndpointVolume))
        _cached_volume = max(0, min(100, int(round(volume_ctrl.GetMasterVolumeLevelScalar() * 100.0))))
        _cached_muted = bool(volume_ctrl.GetMute())
    except Exception:
        pass


def switch_audio_device(target_id):
    """
    Doğrulanmış cihaz kimliğine göre varsayılan çıkış cihazını pycaw (veya varsa NirCmd) ile değiştirir.
    Başarılı olursa cihaz listesini ve ses seviyesini hemen yeniler.
    """
    if not _audio_switch_enabled or not target_id:
        return False

    # Yalnızca PC'nin son gönderdiği audio_devices listesindeki id kabul edilir
    valid_ids = {d["id"] for d in _cached_devices}
    if target_id not in valid_ids:
        return False

    ok_any = False
    if PYCAW_AVAILABLE:
        try:
            AudioUtilities.SetDefaultDevice(
                target_id, roles=[ERole.eConsole, ERole.eMultimedia, ERole.eCommunications]
            )
            ok_any = True
        except Exception:
            try:
                AudioUtilities.SetDefaultDevice(target_id)
                ok_any = True
            except Exception:
                ok_any = False

    if not ok_any and os.path.isfile(NIRCMD_BIN):
        device_name = _cached_nircmd_names.get(target_id)
        if device_name:
            for role in ("1", "0", "2"):
                try:
                    proc = subprocess.run(
                        [NIRCMD_BIN, "setdefaultsounddevice", device_name, role],
                        shell=False,
                        stdout=subprocess.PIPE,
                        stderr=subprocess.PIPE,
                        timeout=3,
                        creationflags=CREATE_NO_WINDOW,
                    )
                    if proc.returncode == 0:
                        ok_any = True
                except (subprocess.SubprocessError, OSError):
                    pass

    if ok_any:
        refresh_audio_devices(force=True)
    return ok_any


def set_system_volume(level):
    """pycaw ile aktif çıkış cihazının ses seviyesini (0-100) ayarlar."""
    global _cached_volume
    if not PYCAW_AVAILABLE:
        return False
    try:
        clamped = max(0, min(100, int(level)))
        enumerator = AudioUtilities.GetDeviceEnumerator()
        default_dev = enumerator.GetDefaultAudioEndpoint(
            EDataFlow.eRender.value, ERole.eMultimedia.value
        )
        iface = default_dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
        volume_ctrl = cast(iface, POINTER(IAudioEndpointVolume))
        volume_ctrl.SetMasterVolumeLevelScalar(clamped / 100.0, None)
        _cached_volume = clamped
        return True
    except Exception:
        return False


def set_system_mute(muted):
    """pycaw ile aktif çıkış cihazını sessize alır veya açar."""
    global _cached_muted
    if not PYCAW_AVAILABLE:
        return False
    try:
        flag = 1 if bool(muted) else 0
        enumerator = AudioUtilities.GetDeviceEnumerator()
        default_dev = enumerator.GetDefaultAudioEndpoint(
            EDataFlow.eRender.value, ERole.eMultimedia.value
        )
        iface = default_dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
        volume_ctrl = cast(iface, POINTER(IAudioEndpointVolume))
        volume_ctrl.SetMute(flag, None)
        _cached_muted = bool(flag)
        return True
    except Exception:
        return False


def send_media_key(action):
    """Windows medya tuşlarını (prev, play_pause, next) SendInput + EXTENDEDKEY + scan code ile gönderir."""
    if sys.platform != "win32":
        return False
    vk_map = {
        "next": 0xB0,        # VK_MEDIA_NEXT_TRACK
        "prev": 0xB1,        # VK_MEDIA_PREV_TRACK
        "play_pause": 0xB3,  # VK_MEDIA_PLAY_PAUSE
    }
    vk = vk_map.get(action)
    if vk is None:
        return False
    try:
        KEYEVENTF_EXTENDEDKEY = 0x0001
        KEYEVENTF_KEYUP = 0x0002

        class MOUSEINPUT(ctypes.Structure):
            _fields_ = [
                ("dx", ctypes.c_long),
                ("dy", ctypes.c_long),
                ("mouseData", ctypes.c_ulong),
                ("dwFlags", ctypes.c_ulong),
                ("time", ctypes.c_ulong),
                ("dwExtraInfo", ctypes.c_void_p),
            ]

        class KEYBDINPUT(ctypes.Structure):
            _fields_ = [
                ("wVk", ctypes.c_ushort),
                ("wScan", ctypes.c_ushort),
                ("dwFlags", ctypes.c_ulong),
                ("time", ctypes.c_ulong),
                ("dwExtraInfo", ctypes.c_void_p),
            ]

        class HARDWAREINPUT(ctypes.Structure):
            _fields_ = [
                ("uMsg", ctypes.c_ulong),
                ("wParamL", ctypes.c_ushort),
                ("wParamH", ctypes.c_ushort),
            ]

        class _INPUTunion(ctypes.Union):
            _fields_ = [
                ("mi", MOUSEINPUT),
                ("ki", KEYBDINPUT),
                ("hi", HARDWAREINPUT),
            ]

        class INPUT(ctypes.Structure):
            _fields_ = [("type", ctypes.c_ulong), ("union", _INPUTunion)]

        user32 = ctypes.WinDLL("user32", use_last_error=True)
        scan = user32.MapVirtualKeyW(vk, 0)
        inp_down = INPUT()
        inp_down.type = 1
        inp_down.union.ki = KEYBDINPUT(vk, scan, KEYEVENTF_EXTENDEDKEY, 0, None)

        inp_up = INPUT()
        inp_up.type = 1
        inp_up.union.ki = KEYBDINPUT(vk, scan, KEYEVENTF_EXTENDEDKEY | KEYEVENTF_KEYUP, 0, None)

        s1 = user32.SendInput(1, ctypes.byref(inp_down), ctypes.sizeof(INPUT))
        time.sleep(0.05)
        s2 = user32.SendInput(1, ctypes.byref(inp_up), ctypes.sizeof(INPUT))
        sent = s1 + s2
        err = ctypes.get_last_error()
        if sent != 2:
            user32.keybd_event(vk, scan, KEYEVENTF_EXTENDEDKEY, 0)
            time.sleep(0.05)
            user32.keybd_event(vk, scan, KEYEVENTF_EXTENDEDKEY | KEYEVENTF_KEYUP, 0)
        try:
            with open(os.path.join(tempfile.gettempdir(), "pcpanel_media_cmd.log"), "a", encoding="utf-8") as lf:
                lf.write(f"{time.strftime('%H:%M:%S')} action={action} sent={sent} err={err}\n")
        except Exception:
            pass
        return True
    except Exception:
        return False


_cmd_lock = threading.Lock()


def apply_cmd_dict(cmd):
    """Hem USB cmd.json hem Wi-Fi HTTP POST /cmd komutlarını ortak işler."""
    global _last_cmd_id
    if not isinstance(cmd, dict):
        return False

    with _cmd_lock:
        cmd_id = cmd.get("id")
        if cmd_id is not None:
            if cmd_id == _last_cmd_id:
                return False
            _last_cmd_id = cmd_id
            _save_last_cmd_id(cmd_id)

        audio_target = cmd.get("audio_device")
        if isinstance(audio_target, str) and audio_target:
            switch_audio_device(audio_target)

        if "volume" in cmd and isinstance(cmd["volume"], (int, float)):
            set_system_volume(cmd["volume"])

        if "mute" in cmd and isinstance(cmd["mute"], bool):
            set_system_mute(cmd["mute"])

        media_action = cmd.get("media")
        if isinstance(media_action, str) and media_action:
            send_media_key(media_action)

        display_target = cmd.get("display_target")
        if isinstance(display_target, str) and display_target in ("tv", "pc"):
            switch_display_target(display_target)

        launch_id = cmd.get("launch_app")
        if isinstance(launch_id, str) and launch_id:
            launch_registered_app(launch_id)

        shortcut_id = cmd.get("shortcut")
        if isinstance(shortcut_id, str) and shortcut_id:
            run_shortcut(shortcut_id)
        return True


def process_tablet_commands():
    """Tabletteki /sdcard/pcpanel/cmd.json dosyasını okur ve yeni komutları işler."""
    global _last_cmd_id

    ok, raw = run_adb(["shell", "cat", REMOTE_CMD_FILE], timeout=3)
    if not ok or not raw or not raw.startswith("{"):
        return

    try:
        cmd = json.loads(raw)
    except ValueError:
        return

    cmd_id = cmd.get("id")
    if cmd_id is None:
        return

    # İlk çalıştırmada (henüz kayıtlı ID yokken) tablette bekleyen eski komutu çalıştırma
    if _last_cmd_id is None:
        _last_cmd_id = cmd_id
        _save_last_cmd_id(cmd_id)
        return

    apply_cmd_dict(cmd)


def is_audio_playing_now():
    """Varsayılan çıkış cihazında anlık ses çıkışı olup olmadığını ölçer."""
    if not PYCAW_AVAILABLE:
        return False
    try:
        enumerator = AudioUtilities.GetDeviceEnumerator()
        default_dev = enumerator.GetDefaultAudioEndpoint(
            EDataFlow.eRender.value, ERole.eMultimedia.value
        )
        iface = default_dev.Activate(IAudioMeterInformation._iid_, CLSCTX_ALL, None)
        meter = cast(iface, POINTER(IAudioMeterInformation))
        return meter.GetPeakValue() > 0.0005
    except Exception:
        return False


async def _fetch_smtc_media_async():
    mgr = await _SMTC.request_async()
    session = mgr.get_current_session()
    if not session:
        return None
    props = await session.try_get_media_properties_async()
    info = session.get_playback_info()
    is_playing = info.playback_status == _SMTCStatus.PLAYING
    return {
        "media_title": (props.title or "").strip(),
        "media_artist": (props.artist or "").strip(),
        "media_playing": bool(is_playing),
    }


def _get_hwnd_process_name(hwnd):
    """Pencere tutamacından süreç adını (ör. spotify.exe, chrome.exe) döner."""
    try:
        pid = ctypes.c_ulong(0)
        ctypes.windll.user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
        if not pid.value:
            return ""
        hproc = ctypes.windll.kernel32.OpenProcess(0x1000, False, pid.value)  # PROCESS_QUERY_LIMITED_INFORMATION
        if not hproc:
            return ""
        try:
            buf = ctypes.create_unicode_buffer(260)
            size = ctypes.c_ulong(260)
            if ctypes.windll.kernel32.QueryFullProcessImageNameW(hproc, 0, buf, ctypes.byref(size)):
                return os.path.basename(buf.value).lower()
        finally:
            ctypes.windll.kernel32.CloseHandle(hproc)
    except Exception:
        pass
    return ""


def _find_window_media_title():
    """Sadece bilinen medya uygulamalarından (YouTube tarayıcıları, Spotify, VLC) medya adını okur."""
    if sys.platform != "win32":
        return "", ""
    items = []
    try:
        user32 = ctypes.windll.user32
        enum_proc = ctypes.WINFUNCTYPE(ctypes.c_bool, ctypes.c_void_p, ctypes.c_void_p)

        def _cb(hwnd, _):
            if user32.IsWindowVisible(hwnd):
                length = user32.GetWindowTextLengthW(hwnd)
                if length > 0:
                    buf = ctypes.create_unicode_buffer(length + 1)
                    user32.GetWindowTextW(hwnd, buf, length + 1)
                    items.append((hwnd, buf.value))
            return True

        user32.EnumWindows(enum_proc(_cb), 0)
    except Exception:
        return "", ""

    for hwnd, t in items:
        proc_name = _get_hwnd_process_name(hwnd)
        # 1. Spotify
        if proc_name == "spotify.exe":
            if t.lower() not in ("spotify", "spotify free", "spotify premium"):
                if " - " in t:
                    parts = t.split(" - ", 1)
                    return parts[1].strip(), parts[0].strip()
                return t.strip(), "Spotify"
        # 2. Tarayıcılar ve YouTube / YouTube Music PWA uygulaması
        elif proc_name in (
            "chrome.exe",
            "chrome_proxy.exe",
            "msedge.exe",
            "msedge_proxy.exe",
            "opera.exe",
            "brave.exe",
            "firefox.exe",
        ):
            for suffix in (
                " - YouTube - Google Chrome",
                " - YouTube - Microsoft Edge",
                " - YouTube - Opera",
                " - YouTube - Brave",
                " - YouTube — Mozilla Firefox",
                " - YouTube Music",
                " - YouTube",
            ):
                if suffix in t:
                    clean = t.split(suffix)[0].strip()
                    if clean and clean.lower() not in ("youtube", "youtube music"):
                        return clean, "YouTube"
            if t.startswith("YouTube - "):
                clean = t[10:].strip()
                if clean:
                    return clean, "YouTube"
        # 3. VLC (Türkçe ve İngilizce başlıklar)
        elif proc_name == "vlc.exe":
            for vlc_suffix in (" - VLC ortam oynatıcısı", " - VLC media player"):
                if t.endswith(vlc_suffix):
                    return t[: -len(vlc_suffix)].strip(), "VLC"
            if t.lower() not in ("vlc ortam oynatıcısı", "vlc media player"):
                return t.strip(), "VLC"
        # 4. Windows Medya Oynatıcı / Filmler ve TV / Klasik Medya Oynatıcılar
        elif proc_name in (
            "microsoft.media.player.exe",
            "video.ui.exe",
            "wmplayer.exe",
            "mpc-hc64.exe",
            "mpc-hc.exe",
            "potplayermini64.exe",
            "potplayermini.exe",
            "mpv.exe",
        ):
            low = t.lower()
            if low not in ("medya oynatıcı", "media player", "filmler ve tv", "movies & tv", "windows media player"):
                return t.strip(), "Medya Oynatıcı"
        # 5. UWP kapsayıcı (Windows Medya Oynatıcı / Filmler ve TV / YouTube PWA başlıkları)
        elif proc_name == "applicationframehost.exe":
            for suffix in (" - Medya Oynatıcı", " - Media Player", " - Filmler ve TV", " - Movies & TV", " - YouTube"):
                if t.endswith(suffix):
                    clean = t[: -len(suffix)].strip()
                    if clean:
                        return clean, suffix.lstrip(" -")
    return "", ""


_media_proc = None
_media_file_path = os.path.join(tempfile.gettempdir(), "pcpanel_media.json")
_media_thumb_local = os.path.join(tempfile.gettempdir(), "pcpanel_media_thumb.jpg")
_last_pushed_thumb_id = ""
REMOTE_MEDIA_THUMB = "/sdcard/pcpanel/media_thumb.jpg"
REMOTE_MEDIA_THUMB_TMP = "/sdcard/pcpanel/media_thumb.jpg.tmp"


def sync_media_thumbnail(thumb_id):
    """Medya kapağı değiştiğinde küçük resmi tablete gönderir."""
    global _last_pushed_thumb_id
    if not thumb_id or thumb_id == _last_pushed_thumb_id:
        return
    if not os.path.isfile(_media_thumb_local):
        return
    pushed, _ = run_adb(["push", _media_thumb_local, REMOTE_MEDIA_THUMB_TMP], timeout=5)
    if pushed:
        moved, _ = run_adb(["shell", "mv", REMOTE_MEDIA_THUMB_TMP, REMOTE_MEDIA_THUMB], timeout=5)
        if moved:
            _last_pushed_thumb_id = thumb_id


def get_media_info():
    """
    Önce evrensel Windows SMTC (media_helper.py -> pcpanel_media.json) üzerinden okur;
    henüz veri yoksa pencere başlığından yedek olarak alır.
    """
    global _media_proc
    helper_path = os.path.join(SCRIPT_DIR, "media_helper.py")
    if WINRT_MEDIA_AVAILABLE and os.path.isfile(helper_path):
        if _media_proc is None or _media_proc.poll() is not None:
            try:
                py_exe = sys.executable
                if py_exe.lower().endswith("pythonw.exe"):
                    py_con = py_exe[:-11] + "python.exe"
                    if os.path.isfile(py_con):
                        py_exe = py_con
                _media_proc = subprocess.Popen(
                    [py_exe, helper_path],
                    stdout=subprocess.DEVNULL,
                    stderr=subprocess.DEVNULL,
                    creationflags=CREATE_NO_WINDOW,
                )
            except Exception:
                pass
        try:
            if os.path.isfile(_media_file_path) and (time.time() - os.path.getmtime(_media_file_path)) < 10:
                with open(_media_file_path, "r", encoding="utf-8") as f:
                    obj = json.load(f)
                if isinstance(obj, dict) and obj.get("media_title"):
                    return {
                        "media_title": str(obj.get("media_title", "")),
                        "media_artist": str(obj.get("media_artist", "")),
                        "media_source": str(obj.get("media_source", "")),
                        "media_thumb_id": str(obj.get("media_thumb_id", "")),
                        "media_pos": int(obj.get("media_pos", 0) or 0),
                        "media_dur": int(obj.get("media_dur", 0) or 0),
                        "media_playing": bool(obj.get("media_playing", False)),
                    }
        except Exception:
            pass

    title, artist = _find_window_media_title()
    playing = is_audio_playing_now()
    return {
        "media_title": title,
        "media_artist": artist,
        "media_playing": playing,
    }


def format_speed(bytes_per_sec):
    """Bayt/saniye hızını okunabilir KB/s veya MB/s metnine çevirir."""
    if bytes_per_sec >= 1024 * 1024:
        return f"{bytes_per_sec / (1024 * 1024):.1f} MB/s"
    return f"{bytes_per_sec / 1024:.0f} KB/s"


def format_uptime():
    """Sistemin açık kalma süresini okunabilir Türkçe metin olarak döner."""
    boot = psutil.boot_time()
    seconds = max(0, int(time.time() - boot))
    days, rem = divmod(seconds, 86400)
    hours, rem = divmod(rem, 3600)
    minutes, _ = divmod(rem, 60)
    if days > 0:
        return f"{days}g {hours}sa {minutes}dk"
    if hours > 0:
        return f"{hours}sa {minutes}dk"
    return f"{minutes}dk"


def get_gpu_metrics():
    """NVIDIA GPU varsa kullanım, sıcaklık ve VRAM bilgisini okur."""
    try:
        proc = subprocess.run(
            [
                NVIDIA_SMI_BIN,
                "--query-gpu=name,temperature.gpu,utilization.gpu,memory.used,memory.total",
                "--format=csv,noheader,nounits",
            ],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            timeout=2,
            creationflags=CREATE_NO_WINDOW,
        )
        if proc.returncode != 0 or not proc.stdout.strip():
            return {}
        parts = [p.strip() for p in proc.stdout.strip().splitlines()[0].split(",")]
        if len(parts) < 5:
            return {}

        name = parts[0].replace("NVIDIA GeForce ", "").strip()
        temp = int(round(float(parts[1])))
        util = max(0, min(100, int(round(float(parts[2])))))
        vram_used_gb = float(parts[3]) / 1024.0
        vram_total_gb = float(parts[4]) / 1024.0
        return {
            "gpu": util,
            "gpu_temp": temp,
            "gpu_name": name,
            "vram_info": f"{vram_used_gb:.1f}/{vram_total_gb:.0f} GB",
        }
    except (subprocess.SubprocessError, OSError, ValueError):
        return {}


_cpu_temp_c = -1
_cpu_clock_mhz = 0.0
_cpu_temp_ts = 0.0
_deepcool_thread_started = False


def _read_deepcool_pub_endpoint():
    """DeepCool servisinin ZeroMQ PUB adresini (host, port) döner."""
    port_file = r"C:\DeepCool\resources\service\x64\port.json"
    try:
        with open(port_file, "r", encoding="utf-8") as f:
            url = json.load(f).get("pubUrl", "")
        if url.startswith("tcp://"):
            host, port_str = url[6:].split(":", 1)
            return host, int(port_str)
    except Exception:
        pass
    return "127.0.0.1", 49152


def _deepcool_reader_loop():
    """Arka planda Deep Cool Helper Service'ten penceresiz olarak CPU sıcaklığını ve frekansını okur."""
    global _cpu_temp_c, _cpu_clock_mhz, _cpu_temp_ts
    decoder = json.JSONDecoder()
    while not _stop_requested:
        sock = None
        try:
            host, port = _read_deepcool_pub_endpoint()
            sock = socket.create_connection((host, port), timeout=3.0)
            greeting = (
                b"\xff\x00\x00\x00\x00\x00\x00\x00\x01\x7f"
                + bytes([3, 0])
                + b"NULL"
                + b"\x00" * 16
                + b"\x00" * 32
            )
            sock.sendall(greeting)
            _ = sock.recv(64)
            props = b"\x05READY\x0bSocket-Type\x00\x00\x00\x03SUB"
            sock.sendall(bytes([0x04, len(props)]) + props)
            sub = b"\x01sdkData"
            sock.sendall(bytes([0x00, len(sub)]) + sub)
            sock.settimeout(5.0)

            buf = b""
            while not _stop_requested:
                chunk = sock.recv(16384)
                if not chunk:
                    break
                buf += chunk
                if len(buf) > 131072:
                    buf = buf[-65536:]
                marker = b"sdkData#"
                pos = buf.rfind(marker)
                if pos != -1:
                    tail = buf[pos + len(marker):].decode("utf-8", errors="ignore").lstrip()
                    try:
                        obj, end_idx = decoder.raw_decode(tail)
                        cpu_obj = obj.get("cpu", {})
                        temp_val = cpu_obj.get("temperature")
                        clock_val = cpu_obj.get("clock")
                        updated = False
                        if isinstance(temp_val, (int, float)) and temp_val > 0:
                            _cpu_temp_c = int(round(temp_val))
                            updated = True
                        if isinstance(clock_val, (int, float)) and clock_val > 0:
                            _cpu_clock_mhz = float(clock_val)
                            updated = True
                        if updated:
                            _cpu_temp_ts = time.monotonic()
                        buf = tail[end_idx:].encode("utf-8", errors="ignore")
                    except ValueError:
                        # Tam JSON henüz gelmediyse sonraki parçayı bekle
                        pass
        except Exception:
            pass
        finally:
            if sock is not None:
                try:
                    sock.close()
                except Exception:
                    pass
        if not _stop_requested:
            time.sleep(3.0)


def start_deepcool_temp_reader():
    """DeepCool arka plan sıcaklık okuyucu iş parçacığını bir kez başlatır."""
    global _deepcool_thread_started
    if _deepcool_thread_started:
        return
    _deepcool_thread_started = True
    t = threading.Thread(target=_deepcool_reader_loop, daemon=True)
    t.start()


def get_cpu_temp():
    """Son 6 saniye içinde okunan CPU sıcaklığını (°C) veya yoksa -1 döner."""
    if _cpu_temp_c > 0 and (time.monotonic() - _cpu_temp_ts) <= 6.0:
        return _cpu_temp_c
    return -1


def get_cpu_clock_ghz():
    """Son 6 saniye içinde DeepCool'dan okunan gerçek CPU frekansını GHz metni olarak döner."""
    if _cpu_clock_mhz > 0 and (time.monotonic() - _cpu_temp_ts) <= 6.0:
        return f"{_cpu_clock_mhz / 1000.0:.2f} GHz"
    return ""


def collect_metrics():
    """CPU, GPU, RAM, disk, ağ hızı, ses cihazları ve saat bilgisini toplar."""
    global _last_net_io, _last_net_time

    now = datetime.now()
    cpu = int(round(psutil.cpu_percent(interval=None)))
    cpu_freq = get_cpu_clock_ghz()
    if not cpu_freq:
        freq = psutil.cpu_freq()
        cpu_freq = f"{freq.current / 1000.0:.2f} GHz" if freq and freq.current else "-- GHz"
    cpu_cores = psutil.cpu_count(logical=False) or psutil.cpu_count() or 0

    vm = psutil.virtual_memory()
    ram = int(round(vm.percent))
    ram_used_gb = vm.used / (1024.0 ** 3)
    ram_total_gb = vm.total / (1024.0 ** 3)

    disk_root = os.path.abspath(os.sep)
    du = psutil.disk_usage(disk_root)
    disk = int(round(du.percent))
    disk_free_gb = int(round(du.free / (1024.0 ** 3)))

    net_now = psutil.net_io_counters()
    t_now = time.monotonic()
    down_bps = 0.0
    up_bps = 0.0
    if _last_net_io is not None and _last_net_time is not None:
        dt = max(0.1, t_now - _last_net_time)
        down_bps = max(0.0, (net_now.bytes_recv - _last_net_io.bytes_recv) / dt)
        up_bps = max(0.0, (net_now.bytes_sent - _last_net_io.bytes_sent) / dt)
    _last_net_io = net_now
    _last_net_time = t_now

    refresh_audio_devices(force=False)
    refresh_active_volume_only()
    load_apps_config()

    data = {
        "cpu": max(0, min(100, cpu)),
        "cpu_freq": cpu_freq,
        "cpu_temp": get_cpu_temp(),
        "cpu_cores": cpu_cores,
        "ram": max(0, min(100, ram)),
        "ram_info": f"{ram_used_gb:.1f} / {ram_total_gb:.0f} GB",
        "disk": max(0, min(100, disk)),
        "disk_info": f"{disk_free_gb} GB Boş",
        "net_down": format_speed(down_bps),
        "net_up": format_speed(up_bps),
        "uptime": format_uptime(),
        "time": now.strftime("%H:%M:%S"),
        "ts": int(time.time()),
        "audio_devices": _cached_devices,
        "audio_active": _cached_active_id,
        "volume": _cached_volume,
        "muted": _cached_muted,
        "display_target": get_display_target(),
        "apps": _cached_apps_public,
        "shortcuts": _SHORTCUTS_PUBLIC,
    }
    data.update(get_media_info())
    data.update(get_gpu_metrics())
    return data


def send_off_signal():
    """Script çıkarken tablete {"state":"off"} göndererek anında uykuya geçmesini sağlar."""
    global _off_sent, _stop_requested
    _stop_requested = True
    if _off_sent:
        return
    _off_sent = True

    try:
        off_obj = {"state": "off", "ts": int(time.time())}
        off_json = json.dumps(off_obj, ensure_ascii=False)
        with _latest_payload_lock:
            _latest_payload_bytes = off_json.encode("utf-8")
        off_tmp = os.path.join(tempfile.gettempdir(), "pcpanel_off.json.tmp")
        with open(off_tmp, "w", encoding="utf-8") as f:
            f.write(off_json)
        pushed, _ = run_adb(["push", off_tmp, REMOTE_TMP], timeout=4)
        if pushed:
            run_adb(["shell", "mv", REMOTE_TMP, REMOTE_FILE], timeout=4)
    except Exception:
        pass


def power_off_tablet():
    """Windows kapanırken tableti ADB üzerinden tamamen kapatır."""
    global _power_off_sent
    send_off_signal()
    if _power_off_sent:
        return
    _power_off_sent = True
    try:
        run_adb(["shell", "reboot", "-p"], timeout=4)
    except Exception:
        pass


def _start_win32_shutdown_listener():
    """pythonw.exe penceresiz çalıştığı için WM_QUERYENDSESSION/WM_ENDSESSION ile PC kapanışını yakalar."""
    if sys.platform != "win32":
        return

    def _loop():
        global _wndproc_ref
        try:
            user32 = ctypes.windll.user32
            kernel32 = ctypes.windll.kernel32
            WM_QUERYENDSESSION = 0x0011
            WM_ENDSESSION = 0x0016

            WNDPROC = ctypes.WINFUNCTYPE(
                ctypes.c_longlong if ctypes.sizeof(ctypes.c_void_p) == 8 else ctypes.c_long,
                wt.HWND, wt.UINT, wt.WPARAM, wt.LPARAM,
            )

            class WNDCLASSEXW(ctypes.Structure):
                _fields_ = [
                    ("cbSize", wt.UINT),
                    ("style", wt.UINT),
                    ("lpfnWndProc", WNDPROC),
                    ("cbClsExtra", ctypes.c_int),
                    ("cbWndExtra", ctypes.c_int),
                    ("hInstance", wt.HINSTANCE),
                    ("hIcon", wt.HICON),
                    ("hCursor", wt.HANDLE),
                    ("hbrBackground", wt.HBRUSH),
                    ("lpszMenuName", wt.LPCWSTR),
                    ("lpszClassName", wt.LPCWSTR),
                    ("hIconSm", wt.HICON),
                ]

            def _wndproc(hwnd, msg, wparam, lparam):
                if msg == WM_QUERYENDSESSION:
                    power_off_tablet()
                    return 1
                if msg == WM_ENDSESSION and wparam:
                    power_off_tablet()
                    return 0
                return user32.DefWindowProcW(hwnd, msg, wparam, lparam)

            _wndproc_ref = WNDPROC(_wndproc)
            hinst = kernel32.GetModuleHandleW(None)
            cls_name = "PCPanelShutdownListener"
            wc = WNDCLASSEXW()
            wc.cbSize = ctypes.sizeof(WNDCLASSEXW)
            wc.lpfnWndProc = _wndproc_ref
            wc.hInstance = hinst
            wc.lpszClassName = cls_name
            user32.RegisterClassExW(ctypes.byref(wc))
            hwnd = user32.CreateWindowExW(0, cls_name, cls_name, 0, 0, 0, 0, 0, None, None, hinst, None)
            if not hwnd:
                return
            msg = wt.MSG()
            while user32.GetMessageW(ctypes.byref(msg), None, 0, 0) > 0:
                user32.TranslateMessage(ctypes.byref(msg))
                user32.DispatchMessageW(ctypes.byref(msg))
        except Exception:
            pass

    threading.Thread(target=_loop, daemon=True).start()


def _handle_signal(signum, frame):
    send_off_signal()
    sys.exit(0)


def _setup_exit_handlers():
    """Windows konsol kapanma, oturum kapatma, SIGTERM ve atexit olaylarını yakalar."""
    global _console_handler_ref
    atexit.register(send_off_signal)
    signal.signal(signal.SIGINT, _handle_signal)
    signal.signal(signal.SIGTERM, _handle_signal)
    _start_win32_shutdown_listener()

    if sys.platform == "win32":
        try:
            handler_type = ctypes.WINFUNCTYPE(ctypes.c_bool, ctypes.c_uint)

            def _win_ctrl_handler(ctrl_type):
                if ctrl_type in (5, 6):
                    power_off_tablet()
                elif ctrl_type in (0, 1, 2):
                    send_off_signal()
                return False

            _console_handler_ref = handler_type(_win_ctrl_handler)
            ctypes.windll.kernel32.SetConsoleCtrlHandler(_console_handler_ref, True)
        except Exception:
            pass


HTTP_PORT = 18765
UDP_DISCOVERY_PORT = 18766
_latest_payload_bytes = b"{}"
_latest_payload_lock = threading.Lock()
_wifi_servers_started = False


class _PanelHttpHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, format, *args):
        return

    def _send_bytes(self, code, content_type, data):
        self.send_response(code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        path = self.path.split("?", 1)[0]
        if path == "/data.json":
            with _latest_payload_lock:
                data = _latest_payload_bytes
            self._send_bytes(200, "application/json; charset=utf-8", data)
            return
        if path == "/media_thumb.jpg":
            if os.path.isfile(_media_thumb_local):
                try:
                    with open(_media_thumb_local, "rb") as f:
                        self._send_bytes(200, "image/jpeg", f.read())
                    return
                except Exception:
                    pass
            self._send_bytes(404, "text/plain", b"not found")
            return
        if path.startswith("/icons/") and path.endswith(".png"):
            fname = os.path.basename(path)
            candidates = [
                os.path.join(SCRIPT_DIR, "icons", fname),
                os.path.join(tempfile.gettempdir(), "pcpanel_icons", fname),
            ]
            icon_path = next((p for p in candidates if os.path.isfile(p)), "")
            if icon_path and os.path.isfile(icon_path):
                try:
                    with open(icon_path, "rb") as f:
                        self._send_bytes(200, "image/png", f.read())
                    return
                except Exception:
                    pass
            self._send_bytes(404, "text/plain", b"not found")
            return
        self._send_bytes(404, "text/plain", b"not found")

    def do_POST(self):
        path = self.path.split("?", 1)[0]
        if path != "/cmd":
            self._send_bytes(404, "text/plain", b"not found")
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(min(length, 65536)).decode("utf-8", errors="ignore")
            cmd = json.loads(raw)
            apply_cmd_dict(cmd)
            self._send_bytes(200, "application/json", b'{"ok":true}')
        except Exception:
            self._send_bytes(400, "application/json", b'{"ok":false}')


def _udp_discovery_loop():
    """Yerel ağdaki tabletlerin PC IP'sini sıfır ayarla bulması için UDP yayın/cevap döngüsü."""
    sock = None
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        sock.bind(("0.0.0.0", UDP_DISCOVERY_PORT))
        sock.settimeout(2.0)
    except Exception:
        if sock is not None:
            try:
                sock.close()
            except Exception:
                pass
        return

    msg_bytes = f"PCPANEL_SERVER:{HTTP_PORT}".encode("ascii")
    last_bcast = 0.0
    while not _stop_requested:
        now_m = time.monotonic()
        if now_m - last_bcast >= 2.0:
            last_bcast = now_m
            try:
                sock.sendto(msg_bytes, ("255.255.255.255", UDP_DISCOVERY_PORT))
            except Exception:
                pass
        try:
            data, addr = sock.recvfrom(256)
            if data and b"PCPANEL_DISCOVER" in data:
                sock.sendto(msg_bytes, addr)
        except socket.timeout:
            pass
        except Exception:
            time.sleep(0.5)
    try:
        sock.close()
    except Exception:
        pass


def start_wifi_servers():
    """Yerel Wi-Fi HTTP sunucusunu ve UDP keşif servisini başlatır."""
    global _wifi_servers_started
    if _wifi_servers_started:
        return
    _wifi_servers_started = True
    try:
        httpd = ThreadingHTTPServer(("0.0.0.0", HTTP_PORT), _PanelHttpHandler)
        httpd.daemon_threads = True
        threading.Thread(target=httpd.serve_forever, daemon=True).start()
    except Exception:
        pass
    threading.Thread(target=_udp_discovery_loop, daemon=True).start()


def main():
    global _latest_payload_bytes
    try:
        with open(os.path.join(SCRIPT_DIR, "panel_boot.log"), "w", encoding="utf-8") as _bf:
            _bf.write(f"started: {datetime.now().isoformat()}\n")
    except Exception:
        pass
    _setup_exit_handlers()
    init_audio_subsystem()
    refresh_audio_devices(force=True)
    start_deepcool_temp_reader()
    start_wifi_servers()

    psutil.cpu_percent(interval=None)
    local_tmp = os.path.join(tempfile.gettempdir(), "pcpanel_data.json.tmp")
    dir_ready = False

    while not _stop_requested:
        loop_start = time.monotonic()

        try:
            payload = collect_metrics()
            json_text = json.dumps(payload, ensure_ascii=False)
            with _latest_payload_lock:
                _latest_payload_bytes = json_text.encode("utf-8")

            if is_device_connected():
                if not dir_ready:
                    dir_ready = ensure_remote_dir()
                    if dir_ready:
                        sync_app_icons(force=False)

                if dir_ready:
                    process_tablet_commands()
                    sync_media_thumbnail(payload.get("media_thumb_id", ""))
                    with open(local_tmp, "w", encoding="utf-8") as f:
                        f.write(json_text)

                    # Önce geçici dosyaya gönder, sonra atomik olarak asıl dosyanın üzerine taşı
                    pushed, _ = run_adb(["push", local_tmp, REMOTE_TMP], timeout=10)
                    if pushed:
                        moved, _ = run_adb(["shell", "mv", REMOTE_TMP, REMOTE_FILE], timeout=10)
                        if not moved:
                            dir_ready = False
                    else:
                        dir_ready = False
            else:
                dir_ready = False
        except Exception:
            dir_ready = False

        elapsed = time.monotonic() - loop_start
        sleep_time = max(0.1, INTERVAL_SEC - elapsed)
        time.sleep(sleep_time)


def _run_watchdog():
    """İşçi süreci çalıştırır; beklenmedik çökmede (ör. 0xc0000005) otomatik yeniden başlatır."""
    while True:
        try:
            proc = subprocess.Popen(
                [sys.executable, os.path.abspath(__file__), "--worker"],
                cwd=SCRIPT_DIR,
                creationflags=CREATE_NO_WINDOW,
            )
            rc = proc.wait()
            if rc == 0:
                break
            try:
                with open(os.path.join(SCRIPT_DIR, "panel_error.log"), "a", encoding="utf-8") as _lf:
                    _lf.write(f"\n[{datetime.now().isoformat()}] WORKER_EXIT code={rc}, restarting...\n")
            except Exception:
                pass
        except Exception:
            pass
        time.sleep(3.0)


if __name__ == "__main__":
    if "--worker" in sys.argv:
        try:
            main()
        except Exception as _fatal_err:
            try:
                import traceback
                _log_path = os.path.join(SCRIPT_DIR, "panel_error.log")
                with open(_log_path, "a", encoding="utf-8") as _lf:
                    _lf.write(f"\n[{datetime.now().isoformat()}] FATAL: {_fatal_err}\n")
                    _lf.write(traceback.format_exc())
            except Exception:
                pass
    else:
        _run_watchdog()
