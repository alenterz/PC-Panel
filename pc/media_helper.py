from datetime import datetime, timezone
import asyncio
import hashlib
import io
import json
import os
import sys
import tempfile

from PIL import Image
from winrt.windows.media.control import (
    GlobalSystemMediaTransportControlsSessionManager as SMTC,
    GlobalSystemMediaTransportControlsSessionPlaybackStatus as PS,
)
from winrt.windows.storage.streams import DataReader

MEDIA_FILE = os.path.join(tempfile.gettempdir(), "pcpanel_media.json")
MEDIA_TMP = MEDIA_FILE + ".tmp"
THUMB_FILE = os.path.join(tempfile.gettempdir(), "pcpanel_media_thumb.jpg")
THUMB_TMP = THUMB_FILE + ".tmp"


def write_media_file(obj):
    with open(MEDIA_TMP, "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False)
    os.replace(MEDIA_TMP, MEDIA_FILE)


def _format_source_name(raw_id):
    if not raw_id:
        return ""
    name = raw_id.strip()
    if "!" in name:
        name = name.split("!")[-1]
    if name.lower().endswith(".exe"):
        name = name[:-4]
    low = name.lower()
    if "chrome" in low:
        return "CHROME"
    if "msedge" in low or "edge" in low:
        return "EDGE"
    if "firefox" in low:
        return "FIREFOX"
    if "spotify" in low:
        return "SPOTIFY"
    if "vlc" in low:
        return "VLC"
    if "youtube" in low:
        return "YOUTUBE"
    return name.upper()[:16]


async def _save_thumbnail_if_changed(props, last_thumb_id):
    if not props or not props.thumbnail:
        return ""
    try:
        stream = await props.thumbnail.open_read_async()
        size = int(stream.size or 0)
        if size <= 0 or size > 4 * 1024 * 1024:
            return ""
        reader = DataReader(stream)
        await reader.load_async(size)
        buf = bytearray(size)
        reader.read_bytes(buf)
        raw_bytes = bytes(buf)
        thumb_id = hashlib.md5(raw_bytes).hexdigest()[:10]
        if thumb_id != last_thumb_id or not os.path.isfile(THUMB_FILE):
            img = Image.open(io.BytesIO(raw_bytes)).convert("RGB")
            w, h = img.size
            side = min(w, h)
            left = (w - side) // 2
            top = (h - side) // 2
            img = img.crop((left, top, left + side, top + side)).resize((160, 160), Image.LANCZOS)
            img.save(THUMB_TMP, "JPEG", quality=88)
            os.replace(THUMB_TMP, THUMB_FILE)
        return thumb_id
    except Exception:
        return ""


def _get_timeline_seconds(session, is_playing):
    try:
        tl = session.get_timeline_properties()
        if not tl:
            return 0, 0
        dur = int(tl.end_time.total_seconds()) if tl.end_time else 0
        if dur <= 0:
            return 0, 0
        pos = tl.position.total_seconds() if tl.position else 0.0
        if is_playing and tl.last_updated_time:
            try:
                now_utc = datetime.now(timezone.utc)
                delta = (now_utc - tl.last_updated_time).total_seconds()
                if 0.0 <= delta <= 14400.0:
                    pos += delta
            except Exception:
                pass
        pos_int = max(0, min(dur, int(pos)))
        return pos_int, dur
    except Exception:
        return 0, 0


async def loop():
    mgr = await SMTC.request_async()
    last_thumb_id = ""
    while True:
        try:
            session = mgr.get_current_session()
            if not session:
                sessions = mgr.get_sessions()
                session = sessions[0] if sessions else None
            if session:
                props = await session.try_get_media_properties_async()
                info = session.get_playback_info()
                is_playing = info.playback_status == PS.PLAYING
                pos_sec, dur_sec = _get_timeline_seconds(session, is_playing)
                thumb_id = await _save_thumbnail_if_changed(props, last_thumb_id)
                last_thumb_id = thumb_id
                out = {
                    "media_title": (props.title or "").strip(),
                    "media_artist": (props.artist or "").strip(),
                    "media_source": _format_source_name(getattr(session, "source_app_user_model_id", "")),
                    "media_thumb_id": thumb_id,
                    "media_pos": pos_sec,
                    "media_dur": dur_sec,
                    "media_playing": is_playing,
                }
            else:
                last_thumb_id = ""
                out = {
                    "media_title": "",
                    "media_artist": "",
                    "media_source": "",
                    "media_thumb_id": "",
                    "media_pos": 0,
                    "media_dur": 0,
                    "media_playing": False,
                }
            write_media_file(out)
        except Exception:
            pass
        await asyncio.sleep(1.2)


if __name__ == "__main__":
    try:
        asyncio.run(loop())
    except Exception:
        sys.exit(0)
