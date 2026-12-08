#!/usr/bin/env python3
"""
Android for Windows (AFW) — Desktop App Manager, APK Installer & Open App Store.

Features:
  - Install / Launch / Uninstall local .apk, .apks, .xapk packages
  - Built-in Open App Store: Aurora Store (Google Play client), F-Droid,
    and curated open-source everyday apps (downloaded directly on demand,
    never bundled in the repo)
  - Hardware & Settings: Phone/Tablet/Desktop window presets, live GPS
    coordinates (gps.txt for LocationManager / navigation apps), Windows
    .apk file association (HKCU, no admin required), and runtime setup
  - Pure Python 3.9+ stdlib + tkinter (zero pip dependencies)

CLI modes:
  python afw_manager.py                 -> Launch GUI
  python afw_manager.py --install x.apk -> Install APK from CLI
  python afw_manager.py --list          -> List installed apps
  python afw_manager.py --self-test     -> Run automated headless self-test
"""

import json
import math
import os
import queue
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import urllib.request
import zipfile
from pathlib import Path

AFW_APP_NAME = "Android for Windows"
_REGISTRY_LOCK = threading.Lock()
_ACTIVE_DOWNLOADS = set()
_MAX_APK_DOWNLOAD_BYTES = 512 * 1024 * 1024
_MAX_MANIFEST_BYTES = 4 * 1024 * 1024

# Open-source curated store catalog (fetched on-demand directly from F-Droid)
STORE_CATALOG = [
    {
        "id": "aurora_store",
        "name": "Aurora Store (Google Play Client)",
        "pkg": "com.aurora.store",
        "category": "App Stores",
        "desc": "Open-source Google Play Store client — browse & install Google Play APKs.",
        "fdroid": "com.aurora.store",
    },
    {
        "id": "fdroid",
        "name": "F-Droid App Store",
        "pkg": "org.fdroid.fdroid",
        "category": "App Stores",
        "desc": "Open-source Android app repository.",
        "fdroid": "org.fdroid.fdroid",
    },
    {
        "id": "opencalculator",
        "name": "OpenCalculator",
        "pkg": "com.darkempire78.opencalculator",
        "category": "Utilities",
        "desc": "Material 3 scientific calculator (verified PASS on AFW).",
        "fdroid": "com.darkempire78.opencalculator",
    },
    {
        "id": "vanilla_music",
        "name": "Vanilla Music",
        "pkg": "ch.blinkenlights.android.vanilla",
        "category": "Media",
        "desc": "Fast, clean local music player (verified PASS on AFW).",
        "fdroid": "ch.blinkenlights.android.vanilla",
    },
    {
        "id": "fossify_music",
        "name": "Fossify Music Player",
        "pkg": "org.fossify.musicplayer",
        "category": "Media",
        "desc": "Modern Material 3 music player (verified PASS on AFW).",
        "fdroid": "org.fossify.musicplayer",
    },
    {
        "id": "fossify_filemanager",
        "name": "Fossify File Manager",
        "pkg": "org.fossify.filemanager",
        "category": "Utilities",
        "desc": "Modern Material 3 file manager (verified PASS on AFW).",
        "fdroid": "org.fossify.filemanager",
    },
    {
        "id": "fossify_clock",
        "name": "Fossify Clock",
        "pkg": "org.fossify.clock",
        "category": "Utilities",
        "desc": "Clock, alarm, timer & stopwatch (verified PASS on AFW).",
        "fdroid": "org.fossify.clock",
    },
    {
        "id": "fossify_notes",
        "name": "Fossify Notes",
        "pkg": "org.fossify.notes",
        "category": "Productivity",
        "desc": "Quick notes & checklists.",
        "fdroid": "org.fossify.notes",
    },
    {
        "id": "markor",
        "name": "Markor",
        "pkg": "net.gsantner.markor",
        "category": "Productivity",
        "desc": "Markdown notes & to-do editor (verified PASS on AFW).",
        "fdroid": "net.gsantner.markor",
    },
    {
        "id": "game_2048",
        "name": "2048 (Privacy Friendly)",
        "pkg": "org.secuso.privacyfriendly2048",
        "category": "Games",
        "desc": "Classic 2048 puzzle game (verified PASS on AFW).",
        "fdroid": "org.secuso.privacyfriendly2048",
    },
    {
        "id": "mupdf_viewer",
        "name": "MuPDF Viewer",
        "pkg": "com.artifex.mupdf.viewer.app",
        "category": "Productivity",
        "desc": "PDF, XPS & eBook viewer with Windows file picker.",
        "fdroid": "com.artifex.mupdf.viewer.app",
    },
    {
        "id": "osmand",
        "name": "OsmAnd~ (Maps & GPS Navigation)",
        "pkg": "net.osmand.plus",
        "category": "Navigation",
        "desc": "Offline maps & turn-by-turn GPS navigation.",
        "fdroid": "net.osmand.plus",
    },
    {
        "id": "organic_maps",
        "name": "Organic Maps (GPS Navigation)",
        "pkg": "app.organicmaps",
        "category": "Navigation",
        "desc": "Fast offline maps & driving/walking navigation.",
        "fdroid": "app.organicmaps",
    },
    {
        "id": "newpipe",
        "name": "NewPipe (YouTube Client)",
        "pkg": "org.schabi.newpipe",
        "category": "Media",
        "desc": "Lightweight open-source YouTube player without Google Play Services.",
        "fdroid": "org.schabi.newpipe",
    },
    {
        "id": "foss_browser",
        "name": "FOSS Browser",
        "pkg": "de.baumann.browser",
        "category": "Internet",
        "desc": "Lightweight open-source Android web browser.",
        "fdroid": "de.baumann.browser",
    },
    {
        "id": "k9_mail",
        "name": "K-9 Mail (Thunderbird)",
        "pkg": "com.fsck.k9",
        "category": "Internet",
        "desc": "Open-source IMAP/POP3/SMTP email client.",
        "fdroid": "com.fsck.k9",
    },
    {
        "id": "gpstest",
        "name": "GPSTest (GPS & Sensors)",
        "pkg": "com.android.gpstest.osmdroid",
        "category": "Navigation",
        "desc": "Real-time GNSS/GPS & compass visualizer.",
        "fdroid": "com.android.gpstest.osmdroid",
    },
]

GPS_PRESETS = {
    "Tel Aviv, Israel": (32.0853, 34.7818),
    "Jerusalem, Israel": (31.7683, 35.2137),
    "Haifa, Israel": (32.7940, 34.9896),
    "New York, USA": (40.7128, -74.0060),
    "London, UK": (51.5074, -0.1278),
    "Tokyo, Japan": (35.6762, 139.6503),
}

WINDOW_PRESETS = {
    "Phone (420x740)": (420, 740),
    "Large Phone (480x854)": (480, 854),
    "Tablet (768x1024)": (768, 1024),
    "Desktop Landscape (1024x720)": (1024, 720),
}


def get_afw_home() -> Path:
    env = os.environ.get("AFW_HOME")
    if env:
        p = Path(env)
    elif os.name == "nt":
        base = os.environ.get("LOCALAPPDATA") or str(Path.home())
        p = Path(base) / "AndroidForWindows"
    else:
        p = Path.home() / ".android-for-windows"
    p.mkdir(parents=True, exist_ok=True)
    return p


def get_install_root() -> Path:
    """Locate the directory containing afw-loader.exe and runtime/."""
    if getattr(sys, "frozen", False):
        here = Path(sys.executable).resolve().parent
        candidates = [here, here.parent, get_afw_home()]
    else:
        here = Path(__file__).resolve().parent
        candidates = [here, here.parent, get_afw_home()]
    for c in candidates:
        if (c / "afw-loader.exe").is_file() or (c / "run_apk.bat").is_file():
            return c
    return here if getattr(sys, "frozen", False) else here.parent


def load_config() -> dict:
    cfg_path = get_afw_home() / "config.json"
    default = {
        "width": 420,
        "height": 740,
        "lat": 32.0853,
        "lon": 34.7818,
    }
    if cfg_path.is_file():
        try:
            data = json.loads(cfg_path.read_text(encoding="utf-8"))
            default.update(data)
        except Exception:
            pass
    return default


def _atomic_write_text(path: Path, text: str) -> None:
    tmp = path.with_name(f".{path.name}.{os.getpid()}.{threading.get_ident()}.tmp")
    tmp.write_text(text, encoding="utf-8")
    os.replace(tmp, path)


def save_config(cfg: dict) -> None:
    home = get_afw_home()
    lat = float(cfg.get("lat", 32.0853))
    lon = float(cfg.get("lon", 34.7818))
    if not (math.isfinite(lat) and -90.0 <= lat <= 90.0):
        raise ValueError(f"Latitude must be between -90 and 90 (got {lat})")
    if not (math.isfinite(lon) and -180.0 <= lon <= 180.0):
        raise ValueError(f"Longitude must be between -180 and 180 (got {lon})")
    w = int(cfg.get("width", 420))
    h = int(cfg.get("height", 740))
    if w < 128 or w > 4096 or h < 128 or h > 4096:
        raise ValueError(f"Window dimensions out of range: {w}x{h}")
    cam_img = str(cfg.get("camera_image", "") or "").strip()
    if any(ord(c) < 32 for c in cam_img):
        raise ValueError("camera_image path contains invalid control characters")
    clean_cfg = {
        "width": w,
        "height": h,
        "lat": lat,
        "lon": lon,
        "camera_image": cam_img,
        "spoof_play_installer": bool(cfg.get("spoof_play_installer", False)),
    }
    _atomic_write_text(home / "config.json", json.dumps(clean_cfg, indent=2, allow_nan=False))
    # Write gps.txt read directly by src/win_host.c afw_host_get_location()
    _atomic_write_text(home / "gps.txt", f"{lat:.6f},{lon:.6f},15.0,0.0,0.0\n")


def load_registry() -> list:
    reg_path = get_afw_home() / "apps.json"
    with _REGISTRY_LOCK:
        if reg_path.is_file():
            try:
                data = json.loads(reg_path.read_text(encoding="utf-8"))
                return data if isinstance(data, list) else []
            except Exception:
                pass
        return []


def save_registry(apps: list) -> None:
    with _REGISTRY_LOCK:
        _atomic_write_text(get_afw_home() / "apps.json", json.dumps(apps, indent=2, allow_nan=False))


def sanitize_id(name: str) -> str:
    s = re.sub(r"[^A-Za-z0-9_.-]+", "_", name).strip("._")
    return s or "app"


def inspect_apk_basic(apk_path: Path) -> dict:
    """Validate ZIP structure and extract basic metadata without external tools."""
    stem = apk_path.stem
    info = {"id": sanitize_id(stem), "name": stem, "pkg": stem, "valid": False}
    try:
        with zipfile.ZipFile(apk_path, "r") as zf:
            names = zf.namelist()
            has_manifest = "AndroidManifest.xml" in names
            has_apks = any(n.lower().endswith(".apk") for n in names)
            if has_manifest or has_apks:
                info["valid"] = True
            # Best-effort package name extraction from AXML string pool (bounded read to prevent zip bombs)
            if has_manifest:
                with zf.open("AndroidManifest.xml") as mf:
                    raw = mf.read(_MAX_MANIFEST_BYTES)
                utf16_matches = re.findall(
                    rb"(?:[a-z]\x00(?:[a-z0-9_]\x00)+(?:\.\x00[a-z]\x00(?:[a-z0-9_]\x00)*){1,6})",
                    raw,
                )
                found = None
                for m in utf16_matches:
                    cand = m.decode("utf-16le", errors="ignore")
                    if "." in cand and not cand.startswith("android.") and len(cand) >= 5:
                        found = cand
                        break
                if not found:
                    utf8_matches = re.findall(rb"[a-z][a-z0-9_]+(?:\.[a-z][a-z0-9_]*){1,6}", raw)
                    for m in utf8_matches:
                        cand = m.decode("ascii", errors="ignore")
                        if "." in cand and not cand.startswith("android.") and len(cand) >= 5:
                            found = cand
                            break
                if found:
                    info["pkg"] = found
    except Exception:
        pass
    return info


def install_local_apk(apk_src: str, display_name: str = None, pkg_hint: str = None) -> dict:
    src = Path(apk_src).resolve()
    if not src.is_file():
        raise FileNotFoundError(f"APK not found: {src}")
    meta = inspect_apk_basic(src)
    if not meta["valid"]:
        raise ValueError(f"File does not appear to be a valid APK/APKS/XAPK: {src.name}")

    pkg = pkg_hint or meta["pkg"]
    app_id = sanitize_id(pkg)
    name = display_name or meta["name"]
    ext = src.suffix.lower()
    if ext not in (".apk", ".apks", ".xapk"):
        ext = ".apk"
    apps_dir = get_afw_home() / "apps" / app_id
    apps_dir.mkdir(parents=True, exist_ok=True)
    # Sanitize stored filename so shell metacharacters in source filenames are never persisted
    dst = apps_dir / f"{app_id}{ext}"
    if src != dst:
        tmp_dst = apps_dir / f".{app_id}.{os.getpid()}.tmp{ext}"
        shutil.copy2(src, tmp_dst)
        os.replace(tmp_dst, dst)

    with _REGISTRY_LOCK:
        reg_path = get_afw_home() / "apps.json"
        apps = []
        if reg_path.is_file():
            try:
                loaded = json.loads(reg_path.read_text(encoding="utf-8"))
                if isinstance(loaded, list):
                    apps = [a for a in loaded if a.get("id") != app_id]
            except Exception:
                apps = []
        entry = {
            "id": app_id,
            "name": name,
            "pkg": pkg,
            "apk_path": str(dst),
        }
        apps.append(entry)
        _atomic_write_text(reg_path, json.dumps(apps, indent=2, allow_nan=False))
    return entry


def uninstall_app(app_id: str) -> bool:
    with _REGISTRY_LOCK:
        reg_path = get_afw_home() / "apps.json"
        apps = []
        if reg_path.is_file():
            try:
                loaded = json.loads(reg_path.read_text(encoding="utf-8"))
                if isinstance(loaded, list):
                    apps = loaded
            except Exception:
                apps = []
        kept = [a for a in apps if a.get("id") != app_id]
        if len(kept) == len(apps):
            return False
        _atomic_write_text(reg_path, json.dumps(kept, indent=2, allow_nan=False))
    app_dir = get_afw_home() / "apps" / sanitize_id(app_id)
    if app_dir.exists():
        shutil.rmtree(app_dir, ignore_errors=True)
    return True


def fetch_fdroid_apk_url(pkg: str) -> str:
    api = f"https://f-droid.org/api/v1/packages/{pkg}"
    req = urllib.request.Request(api, headers={"User-Agent": "AndroidForWindows/0.5"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        data = json.loads(resp.read().decode("utf-8"))
    ver = data.get("suggestedVersionCode")
    if not ver:
        pkgs = data.get("packages") or []
        if not pkgs or not isinstance(pkgs[0], dict):
            raise RuntimeError(f"No downloadable package found on F-Droid for {pkg}")
        ver = pkgs[0].get("versionCode")
    try:
        ver_int = int(ver)
        if ver_int <= 0:
            raise ValueError("non-positive")
    except (TypeError, ValueError):
        raise RuntimeError(f"Invalid versionCode from F-Droid for {pkg}: {ver!r}")
    return f"https://f-droid.org/repo/{pkg}_{ver_int}.apk"


def install_from_store(item: dict, progress_cb=None) -> dict:
    pkg = item["fdroid"]
    if progress_cb:
        progress_cb(f"Resolving {item['name']} on F-Droid...")
    url = fetch_fdroid_apk_url(pkg)
    if progress_cb:
        progress_cb(f"Downloading {pkg}...")
    with tempfile.TemporaryDirectory() as td:
        tmp_apk = Path(td) / f"{sanitize_id(pkg)}.apk"
        req = urllib.request.Request(url, headers={"User-Agent": "AndroidForWindows/0.5"})
        total = 0
        with urllib.request.urlopen(req, timeout=120) as resp, open(tmp_apk, "wb") as out:
            while True:
                chunk = resp.read(65536)
                if not chunk:
                    break
                total += len(chunk)
                if total > _MAX_APK_DOWNLOAD_BYTES:
                    raise RuntimeError(f"Download exceeded maximum allowed APK size ({_MAX_APK_DOWNLOAD_BYTES} bytes)")
                out.write(chunk)
        if progress_cb:
            progress_cb(f"Installing {item['name']}...")
        return install_local_apk(str(tmp_apk), display_name=item["name"], pkg_hint=pkg)


def _der_read_tlv(buf: bytes, off: int):
    tag = buf[off]
    off += 1
    b = buf[off]
    off += 1
    if b & 0x80:
        n = b & 0x7F
        length = int.from_bytes(buf[off:off + n], "big")
        off += n
    else:
        length = b
    return tag, off, off + length


def _cert_subject_hash_old(der: bytes) -> str:
    import hashlib
    tag, p, _ = _der_read_tlv(der, 0)
    if tag != 0x30:
        return ""
    tag, p, _ = _der_read_tlv(der, p)
    if tag != 0x30:
        return ""
    t, _, nxt = _der_read_tlv(der, p)
    if t == 0xA0:
        p = nxt
    for _ in range(4):
        _, _, p = _der_read_tlv(der, p)
    subj_start = p
    t, _, subj_end = _der_read_tlv(der, p)
    if t != 0x30:
        return ""
    h = hashlib.md5(der[subj_start:subj_end]).digest()
    return f"{int.from_bytes(h[:4], 'little'):08x}"


def ensure_windows_cacerts(root: Path) -> None:
    """Ensure Android Conscrypt CA cert store exists (export from Windows ROOT store if missing)."""
    targets = []
    if (root / "runtime" / "art").is_dir() or not (root / "bionic" / "art").is_dir():
        targets.append(root / "runtime" / "art" / "etc" / "security" / "cacerts")
    if (root / "bionic" / "art").is_dir():
        targets.append(root / "bionic" / "art" / "etc" / "security" / "cacerts")
    missing = []
    for cacerts_dir in targets:
        try:
            if cacerts_dir.is_dir() and len(list(cacerts_dir.iterdir())) >= 10:
                continue
        except OSError:
            pass
        missing.append(cacerts_dir)
    if not missing or os.name != "nt":
        return
    try:
        import base64
        import ssl
        certs = ssl.enum_certificates("ROOT")
        if not certs:
            return
        pem_files = []
        counts = {}
        for cert_der, encoding, trust in certs:
            if encoding != "x509_asn" or not cert_der:
                continue
            try:
                h = _cert_subject_hash_old(cert_der)
                if not h:
                    continue
                idx = counts.get(h, 0)
                counts[h] = idx + 1
                b64 = base64.encodebytes(cert_der).decode("ascii")
                pem = "-----BEGIN CERTIFICATE-----\n" + b64 + "-----END CERTIFICATE-----\n"
                pem_files.append((f"{h}.{idx}", pem))
            except Exception:
                continue
        for cacerts_dir in missing:
            try:
                cacerts_dir.mkdir(parents=True, exist_ok=True)
                for fname, pem in pem_files:
                    (cacerts_dir / fname).write_text(pem, encoding="ascii")
            except Exception:
                continue
    except Exception:
        pass


def launch_apk(apk_path: str) -> subprocess.Popen:
    root = get_install_root()
    ensure_windows_cacerts(root)
    cfg = load_config()
    save_config(cfg)  # ensure gps.txt is up to date
    loader = root / "afw-loader.exe"
    w = str(int(cfg.get("width", 420)))
    h = str(int(cfg.get("height", 740)))
    env = os.environ.copy()
    cam_img = str(cfg.get("camera_image", "") or "").strip()
    if cam_img and not any(ord(c) < 32 for c in cam_img):
        env["AFW_CAMERA_IMAGE"] = cam_img
    if cfg.get("spoof_play_installer"):
        env["AFW_INSTALLER_PKG"] = "com.android.vending"
    if loader.is_file():
        cmd = [str(loader), "--apk", str(apk_path), f"--runtime-dir={root}", f"--width={w}", f"--height={h}"]
    else:
        cmd = [str(root / "run_apk.bat"), str(apk_path), f"--width={w}", f"--height={h}"]
    log_path = root / "last_launch.log"
    kwargs = {"cwd": str(root), "env": env}
    if os.name == "nt" and hasattr(subprocess, "CREATE_NO_WINDOW"):
        kwargs["creationflags"] = subprocess.CREATE_NO_WINDOW
    log_fh = None
    try:
        log_fh = open(log_path, "wb")
        kwargs["stdout"] = log_fh
        kwargs["stderr"] = subprocess.STDOUT
    except Exception:
        log_fh = None
    proc = subprocess.Popen(cmd, **kwargs)
    if log_fh is not None:
        try:
            log_fh.close()  # child inherited the handle
        except Exception:
            pass
    proc._afw_log_path = log_path
    return proc


def register_apk_association() -> tuple:
    """Register .apk/.apks/.xapk in HKCU\\Software\\Classes (no admin required)."""
    if os.name != "nt":
        return False, "File association is only supported on Windows."
    try:
        import ctypes
        import winreg
        root = get_install_root()
        loader = root / "afw-loader.exe"
        run_bat = root / "run_apk.bat"
        if loader.is_file():
            # Invoke afw-loader.exe directly so untrusted filenames never pass through cmd.exe
            open_cmd = f'"{loader}" --apk "%1" --runtime-dir="{root}"'
        elif run_bat.is_file():
            open_cmd = f'"{run_bat}" "%1"'
        else:
            return False, f"Neither afw-loader.exe nor run_apk.bat found in {root}"
        prog_id = "AndroidForWindows.APK"
        with winreg.CreateKey(winreg.HKEY_CURRENT_USER, rf"Software\Classes\{prog_id}") as k:
            winreg.SetValueEx(k, "", 0, winreg.REG_SZ, "Android Package (Android for Windows)")
        with winreg.CreateKey(winreg.HKEY_CURRENT_USER, rf"Software\Classes\{prog_id}\shell\open\command") as k:
            winreg.SetValueEx(k, "", 0, winreg.REG_SZ, open_cmd)
        for ext in (".apk", ".apks", ".xapk"):
            with winreg.CreateKey(winreg.HKEY_CURRENT_USER, rf"Software\Classes\{ext}") as k:
                winreg.SetValueEx(k, "", 0, winreg.REG_SZ, prog_id)
        try:
            ctypes.windll.shell32.SHChangeNotify(0x08000000, 0x0000, None, None)
        except Exception:
            pass
        return True, "Associated .apk, .apks, and .xapk with Android for Windows."
    except Exception as e:
        return False, str(e)


def run_self_test() -> int:
    """Automated headless self-test for CI verification."""
    prev_home = os.environ.get("AFW_HOME")
    try:
        with tempfile.TemporaryDirectory() as td:
            os.environ["AFW_HOME"] = td
            # 1. Config & gps.txt write + NaN/range rejection
            cfg = load_config()
            cfg["lat"] = 31.7683
            cfg["lon"] = 35.2137
            cfg["width"] = 480
            cfg["height"] = 854
            save_config(cfg)
            gps_txt = (Path(td) / "gps.txt").read_text(encoding="utf-8").strip()
            assert gps_txt.startswith("31.768300,35.213700,"), f"bad gps.txt: {gps_txt}"
            for bad_lat, bad_lon in ((99.0, 0.0), (0.0, -200.0), (float("nan"), 0.0), (float("inf"), 0.0)):
                try:
                    save_config({"width": 420, "height": 740, "lat": bad_lat, "lon": bad_lon})
                    raise AssertionError(f"Expected ValueError for GPS ({bad_lat}, {bad_lon})")
                except ValueError:
                    pass

            # 2. Verify UTF-16LE package extraction without pkg_hint & metacharacter filename sanitization
            fake_apk = Path(td) / "demo & calc.apk"
            with zipfile.ZipFile(fake_apk, "w") as zf:
                zf.writestr("AndroidManifest.xml", b"\x00\x00" + "com.example.demoapp".encode("utf-16le") + b"\x00\x00")
                zf.writestr("classes.dex", b"dex\n035\x00")
            entry = install_local_apk(str(fake_apk), display_name="Demo App")
            assert entry["pkg"] == "com.example.demoapp", f"UTF-16LE pkg extraction failed: {entry}"
            assert entry["id"] == "com.example.demoapp"
            assert "&" not in Path(entry["apk_path"]).name
            assert Path(entry["apk_path"]).is_file()
            assert len(load_registry()) == 1

            # 3. Verify invalid non-APK file is rejected & path traversal ID is sanitized
            bad_apk = Path(td) / "not_an_apk.apk"
            bad_apk.write_bytes(b"not a zip")
            try:
                install_local_apk(str(bad_apk))
                raise AssertionError("Expected ValueError for invalid APK")
            except ValueError:
                pass
            assert sanitize_id("../../evil") == "evil"

            # 4. Verify store catalog has unique IDs and includes Aurora Store, F-Droid, and navigation apps
            id_list = [i["id"] for i in STORE_CATALOG]
            ids = set(id_list)
            assert len(id_list) == len(ids), f"Duplicate IDs in STORE_CATALOG: {id_list}"
            assert "aurora_store" in ids and "fdroid" in ids and "osmand" in ids and "opencalculator" in ids

            # 5. Uninstall cleanly
            assert uninstall_app("com.example.demoapp") is True
            assert len(load_registry()) == 0
            assert not (Path(td) / "apps" / "com.example.demoapp").exists()
    finally:
        if prev_home is None:
            os.environ.pop("AFW_HOME", None)
        else:
            os.environ["AFW_HOME"] = prev_home

    print("afw_manager self-test: PASS (config/GPS validation, UTF-16LE manifest, filename sanitization, install/list/uninstall, store catalog)")
    return 0


def run_gui() -> int:
    import tkinter as tk
    from tkinter import filedialog, messagebox, ttk

    root = tk.Tk()
    root.title("אנדרואיד לווינדוס — מנהל אפליקציות וחנות")
    root.geometry("860x620")
    root.minsize(740, 540)

    style = ttk.Style()
    try:
        style.theme_use("clam")
    except Exception:
        pass

    status_var = tk.StringVar(value="מוכן — לחץ על 'חנות אפליקציות' להורדה או '+ התקן קובץ APK מהמחשב'")
    install_root = get_install_root()
    rt_ok = (install_root / "runtime" / "libc.so").is_file()

    # Header bar
    hdr = ttk.Frame(root, padding=10)
    hdr.pack(fill="x")
    ttk.Label(hdr, text="אנדרואיד לווינדוס (Android for Windows)", font=("Segoe UI", 15, "bold")).pack(side="right")
    rt_label = ttk.Label(
        hdr,
        text="מנוע Android 14 ART: מוכן ✓" if rt_ok else "מנוע Android 14 ART: לא מותקן (לחץ התקנה בהגדרות)",
        foreground="#16A34A" if rt_ok else "#DC2626",
        font=("Segoe UI", 10, "bold"),
    )
    rt_label.pack(side="left")

    nb = ttk.Notebook(root)
    nb.pack(fill="both", expand=True, padx=10, pady=(0, 6))

    ui_queue: "queue.Queue" = queue.Queue()

    # --- Tab 1: Installed Apps ---
    tab_apps = ttk.Frame(nb, padding=10)
    nb.add(tab_apps, text="אפליקציות מותקנות")

    ttk.Label(
        tab_apps,
        text="כדי להתחיל: בחר אפליקציה מהלשונית 'חנות אפליקציות' או לחץ '+ התקן קובץ APK מהמחשב', ולאחר מכן לחץ פעמיים על האפליקציה כדי להפעיל אותה.",
        foreground="#334155",
        wraplength=800,
        justify="right",
    ).pack(anchor="e", pady=(0, 8))

    btn_bar = ttk.Frame(tab_apps)
    btn_bar.pack(fill="x", pady=(0, 8))

    apps_tree = ttk.Treeview(tab_apps, columns=("pkg", "path"), show="tree headings", height=15)
    apps_tree.heading("#0", text="שם האפליקציה")
    apps_tree.heading("pkg", text="חבילה (Package)")
    apps_tree.heading("path", text="מיקום קובץ APK")
    apps_tree.column("#0", width=220)
    apps_tree.column("pkg", width=230)
    apps_tree.column("path", width=340)
    apps_tree.pack(fill="both", expand=True)

    def refresh_apps():
        for row in apps_tree.get_children():
            apps_tree.delete(row)
        for a in load_registry():
            apps_tree.insert("", "end", iid=a["id"], text=a["name"], values=(a["pkg"], a["apk_path"]))

    def launch_and_watch(app_entry: dict):
        try:
            proc = launch_apk(app_entry["apk_path"])
            status_var.set(f"מפעיל את {app_entry['name']}...")
            log_path = getattr(proc, "_afw_log_path", None)

            def _watch():
                try:
                    rc = proc.wait(timeout=8)
                except subprocess.TimeoutExpired:
                    return  # still running after 8s -> launched successfully!
                if rc != 0:
                    tail = ""
                    if log_path and Path(log_path).is_file():
                        try:
                            raw_lines = Path(log_path).read_text(encoding="utf-8", errors="replace").splitlines()
                            filtered = []
                            for ln in raw_lines:
                                if ln.startswith("Linux syscalls made:"):
                                    break
                                if ln.startswith("UNPROVEN-DETAIL") or "[audit] UNPROVEN:" in ln:
                                    continue
                                if ln.strip():
                                    filtered.append(ln)
                            tail = "\n".join(filtered[-18:] if filtered else raw_lines[-15:])
                        except Exception:
                            pass
                    msg = f"האפליקציה {app_entry['name']} נסגרה עם שגיאה (קוד {rc})."
                    if tail:
                        msg += f"\n\nפרטי שגיאה (last_launch.log):\n{tail}"
                    ui_queue.put(("status", f"שגיאה בהפעלת {app_entry['name']} (קוד {rc})"))
                    ui_queue.put(("launch_error", msg))

            threading.Thread(target=_watch, daemon=True).start()
        except Exception as e:
            messagebox.showerror("שגיאת הפעלה", str(e))

    def on_install_apk():
        p = filedialog.askopenfilename(
            title="בחר קובץ APK / APKS / XAPK מהמחשב",
            filetypes=[("חבילות אנדרואיד", "*.apk *.apks *.xapk"), ("כל הקבצים", "*.*")],
        )
        if not p:
            return
        try:
            entry = install_local_apk(p)
            refresh_apps()
            apps_tree.selection_set(entry["id"])
            status_var.set(f"הותקן בהצלחה: {entry['name']} ({entry['pkg']})")
            if messagebox.askyesno("ההתקנה הושלמה", f"האפליקציה {entry['name']} הותקנה בהצלחה!\nלהפעיל אותה עכשיו?"):
                launch_and_watch(entry)
        except Exception as e:
            messagebox.showerror("ההתקנה נכשלה", str(e))

    def on_launch_selected():
        sel = apps_tree.selection()
        if not sel:
            messagebox.showinfo("הפעלת אפליקציה", "בחר קודם אפליקציה מהרשימה (או התקן אפליקציה מהחנות).")
            return
        app_id = sel[0]
        for a in load_registry():
            if a["id"] == app_id:
                launch_and_watch(a)
                return

    def on_uninstall_selected():
        sel = apps_tree.selection()
        if not sel:
            return
        app_id = sel[0]
        if messagebox.askyesno("הסרת התקנה", f"להסיר את {app_id} מהמחשב?"):
            uninstall_app(app_id)
            refresh_apps()
            status_var.set(f"הוסר: {app_id}")

    ttk.Button(btn_bar, text="+ התקן קובץ APK מהמחשב...", command=on_install_apk).pack(side="right", padx=(6, 0))
    ttk.Button(btn_bar, text="▶ הפעל אפליקציה", command=on_launch_selected).pack(side="right", padx=(6, 0))
    ttk.Button(btn_bar, text="הסר התקנה", command=on_uninstall_selected).pack(side="right")
    apps_tree.bind("<Double-1>", lambda _e: on_launch_selected())
    refresh_apps()

    # --- Tab 2: Open App Store (Aurora Store / F-Droid) ---
    tab_store = ttk.Frame(nb, padding=10)
    nb.add(tab_store, text="חנות אפליקציות (Play / F-Droid)")

    ttk.Label(
        tab_store,
        text="בחר אפליקציה מהרשימה ולחץ 'הורד והתקן' (אפשר להתקין את Aurora Store כדי להוריד אפליקציות ישירות מ-Google Play):",
        wraplength=800,
        justify="right",
    ).pack(anchor="e", pady=(0, 8))

    store_tree = ttk.Treeview(tab_store, columns=("cat", "desc"), show="tree headings", height=15)
    store_tree.heading("#0", text="אפליקציה")
    store_tree.heading("cat", text="קטגוריה")
    store_tree.heading("desc", text="תיאור")
    store_tree.column("#0", width=220)
    store_tree.column("cat", width=110)
    store_tree.column("desc", width=460)
    store_tree.pack(fill="both", expand=True)

    for item in STORE_CATALOG:
        store_tree.insert("", "end", iid=item["id"], text=item["name"], values=(item["category"], item["desc"]))

    def poll_ui_queue():
        try:
            while True:
                kind, payload = ui_queue.get_nowait()
                if kind == "status":
                    status_var.set(payload)
                elif kind == "refresh":
                    refresh_apps()
                elif kind == "error":
                    messagebox.showerror("ההורדה מהחנות נכשלה", payload)
                elif kind == "launch_error":
                    messagebox.showerror("שגיאה בהפעלת אפליקציה", payload)
        except queue.Empty:
            pass
        if root.winfo_exists():
            root.after(100, poll_ui_queue)

    root.after(100, poll_ui_queue)

    def on_store_install():
        sel = store_tree.selection()
        if not sel:
            messagebox.showinfo("חנות אפליקציות", "בחר אפליקציה מהרשימה כדי להוריד ולהתקין.")
            return
        item = next((i for i in STORE_CATALOG if i["id"] == sel[0]), None)
        if not item:
            return
        if item["id"] in _ACTIVE_DOWNLOADS:
            status_var.set(f"{item['name']} כבר בתהליך הורדה...")
            return
        _ACTIVE_DOWNLOADS.add(item["id"])

        def worker():
            try:
                entry = install_from_store(item, progress_cb=lambda m: ui_queue.put(("status", m)))
                ui_queue.put(("refresh", None))
                ui_queue.put(("status", f"הותקן {entry['name']}! עבור ללשונית 'אפליקציות מותקנות' כדי להפעיל."))
            except Exception as e:
                ui_queue.put(("status", f"ההורדה נכשלה: {e}"))
                ui_queue.put(("error", str(e)))
            finally:
                _ACTIVE_DOWNLOADS.discard(item["id"])

        threading.Thread(target=worker, daemon=True).start()

    store_btns = ttk.Frame(tab_store)
    store_btns.pack(fill="x", pady=(8, 0))
    ttk.Button(store_btns, text="⬇ הורד והתקן אפליקציה נבחרת", command=on_store_install).pack(side="right")
    store_tree.bind("<Double-1>", lambda _e: on_store_install())

    # --- Tab 3: Hardware & Settings ---
    tab_set = ttk.Frame(nb, padding=12)
    nb.add(tab_set, text="הגדרות וחומרה")
    cfg = load_config()

    ttk.Label(tab_set, text="גודל חלון:", font=("Segoe UI", 10, "bold")).grid(row=0, column=0, sticky="w", pady=4)
    size_var = tk.StringVar(value="Phone (420x740)")
    for k, (pw, ph) in WINDOW_PRESETS.items():
        if pw == cfg.get("width") and ph == cfg.get("height"):
            size_var.set(k)
    ttk.Combobox(tab_set, textvariable=size_var, values=list(WINDOW_PRESETS.keys()), state="readonly", width=30).grid(
        row=0, column=1, sticky="w", padx=8, pady=4
    )

    ttk.Label(tab_set, text="מיקום GPS (למפות / וויז):", font=("Segoe UI", 10, "bold")).grid(
        row=1, column=0, sticky="w", pady=4
    )
    gps_var = tk.StringVar(value="Custom")
    lat_var = tk.StringVar(value=str(cfg.get("lat", 32.0853)))
    lon_var = tk.StringVar(value=str(cfg.get("lon", 34.7818)))

    def on_gps_preset(_e=None):
        p = GPS_PRESETS.get(gps_var.get())
        if p:
            lat_var.set(str(p[0]))
            lon_var.set(str(p[1]))

    gps_cb = ttk.Combobox(tab_set, textvariable=gps_var, values=list(GPS_PRESETS.keys()), state="readonly", width=30)
    gps_cb.grid(row=1, column=1, sticky="w", padx=8, pady=4)
    gps_cb.bind("<<ComboboxSelected>>", on_gps_preset)

    coord_fr = ttk.Frame(tab_set)
    coord_fr.grid(row=2, column=1, sticky="w", padx=8, pady=4)
    ttk.Label(coord_fr, text="Lat:").pack(side="left")
    ttk.Entry(coord_fr, textvariable=lat_var, width=12).pack(side="left", padx=(4, 12))
    ttk.Label(coord_fr, text="Lon:").pack(side="left")
    ttk.Entry(coord_fr, textvariable=lon_var, width=12).pack(side="left", padx=4)

    def on_save_settings():
        try:
            w, h = WINDOW_PRESETS.get(size_var.get(), (420, 740))
            new_cfg = load_config()
            new_cfg.update({
                "width": w,
                "height": h,
                "lat": float(lat_var.get()),
                "lon": float(lon_var.get()),
            })
            save_config(new_cfg)
            status_var.set(f"ההגדרות נשמרו ({w}x{h}, GPS {new_cfg['lat']:.4f}, {new_cfg['lon']:.4f})")
        except Exception as e:
            messagebox.showerror("הגדרות שגויות", str(e))

    def on_setup_runtime():
        if getattr(sys, "frozen", False):
            subprocess.Popen([sys.executable, "--setup-runtime"], cwd=str(install_root))
            status_var.set("מפעיל התקנת/תיקון מנוע Android 14 ברקע...")
            return
        fetch_py = install_root / "tools" / "fetch_bionic.py"
        if fetch_py.is_file():
            kwargs = {"cwd": str(install_root)}
            if os.name == "nt" and hasattr(subprocess, "CREATE_NEW_CONSOLE"):
                kwargs["creationflags"] = subprocess.CREATE_NEW_CONSOLE
            subprocess.Popen([sys.executable, "-I", str(fetch_py), "runtime", "--art-full"], **kwargs)
            status_var.set("נפתח חלון התקנת מנוע Android 14...")
        else:
            messagebox.showinfo("התקנה", "הרץ: afw-manager.exe --setup-runtime")

    def on_associate():
        ok, msg = register_apk_association()
        status_var.set("שויכו קובצי .apk / .apks / .xapk בהצלחה" if ok else msg)
        if not ok:
            messagebox.showerror("שיוך קבצים", msg)

    act_fr = ttk.Frame(tab_set)
    act_fr.grid(row=3, column=0, columnspan=2, sticky="w", pady=12)
    ttk.Button(act_fr, text="שמור הגדרות", command=on_save_settings).pack(side="left", padx=(0, 8))
    ttk.Button(act_fr, text="שייך קובצי APK בווינדוס", command=on_associate).pack(side="left", padx=(0, 8))
    ttk.Button(act_fr, text="התקן / תקן מנוע Android 14", command=on_setup_runtime).pack(side="left")

    hw_info = (
        "רכיבי מחשב פעילים:\n"
        "  • שמע ומיקרופון: WinMM / Media Foundation\n"
        "  • מגע, עכבר, גלגלת ומקלדת עברית/אנגלית מלאה (קליק ימני = חזרה)\n"
        "  • דפדפן מובנה: Microsoft Edge WebView2 (Chromium)\n"
        "  • קבצים, לוח העתקה ומצלמה וירטואלית לצ'קים ומסמכים\n"
        "  • מנוע האצת ARM64 → x86-64 JIT (2MB RAM בלבד)"
    )
    ttk.Label(tab_set, text=hw_info, justify="right", foreground="#475569").grid(
        row=4, column=0, columnspan=2, sticky="e", pady=(12, 0)
    )

    # Status bar
    ttk.Label(root, textvariable=status_var, relief="sunken", anchor="e", padding=(8, 4)).pack(fill="x", side="bottom")
    root.mainloop()
    return 0


def run_setup_runtime() -> int:
    """Download and extract Android 14 x86_64 ART runtime into <install_root>/runtime."""
    import traceback
    install_root = get_install_root()
    log_path = install_root / "setup_runtime.log"
    prev_cwd = os.getcwd()
    prev_argv = sys.argv[:]
    prev_out, prev_err = sys.stdout, sys.stderr
    log_fh = None
    try:
        log_fh = open(log_path, "w", encoding="utf-8", errors="replace")
        if getattr(sys, "frozen", False) or sys.stdout is None:
            sys.stdout = log_fh
            sys.stderr = log_fh
        tools_dir = str(install_root / "tools")
        if tools_dir not in sys.path:
            sys.path.insert(0, tools_dir)
        os.chdir(str(install_root))
        import fetch_bionic  # type: ignore
        sys.argv = ["fetch_bionic.py", "runtime", "--art-full"]
        rc = fetch_bionic.main()
        return int(rc) if isinstance(rc, int) else 0
    except SystemExit as se:
        if isinstance(se.code, str) and se.code:
            print(se.code, file=sys.stderr, flush=True)
            return 1
        return int(se.code) if isinstance(se.code, int) else (0 if se.code is None else 1)
    except Exception:
        traceback.print_exc(file=sys.stderr)
        return 1
    finally:
        sys.stdout, sys.stderr = prev_out, prev_err
        if log_fh is not None:
            try:
                log_fh.close()
            except Exception:
                pass
        sys.argv = prev_argv
        try:
            os.chdir(prev_cwd)
        except Exception:
            pass


def main() -> int:
    args = sys.argv[1:]
    if "-h" in args or "--help" in args:
        print("Usage: afw_manager.py [--install <app.apk>] [--list] [--associate] [--setup-runtime] [--self-test]")
        return 0
    if "--self-test" in args:
        return run_self_test()
    if "--setup-runtime" in args:
        rc = run_setup_runtime()
        ensure_windows_cacerts(get_install_root())
        return rc
    if "--list" in args:
        for a in load_registry():
            print(f"{a['name']} ({a['pkg']}) -> {a['apk_path']}")
        return 0
    if "--install" in args:
        idx = args.index("--install")
        if idx + 1 >= len(args):
            print("Usage: afw_manager.py --install <app.apk>", file=sys.stderr)
            return 2
        try:
            entry = install_local_apk(args[idx + 1])
            print(f"Installed: {entry['name']} ({entry['pkg']}) -> {entry['apk_path']}")
            return 0
        except Exception as e:
            print(f"Install failed: {e}", file=sys.stderr)
            return 1
    if "--associate" in args:
        ensure_windows_cacerts(get_install_root())
        ok, msg = register_apk_association()
        print(msg)
        return 0 if ok else 1
    if args:
        print(f"Unknown arguments: {' '.join(args)}", file=sys.stderr)
        return 2
    return run_gui()


if __name__ == "__main__":
    sys.exit(main())
