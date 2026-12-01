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
import os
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
    here = Path(__file__).resolve().parent
    candidates = [here, here.parent, get_afw_home()]
    for c in candidates:
        if (c / "afw-loader.exe").is_file() or (c / "run_apk.bat").is_file():
            return c
    return here.parent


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


def save_config(cfg: dict) -> None:
    home = get_afw_home()
    (home / "config.json").write_text(json.dumps(cfg, indent=2), encoding="utf-8")
    # Write gps.txt read directly by src/win_host.c afw_host_get_location()
    lat = float(cfg.get("lat", 32.0853))
    lon = float(cfg.get("lon", 34.7818))
    (home / "gps.txt").write_text(f"{lat:.6f},{lon:.6f},15.0,0.0,0.0\n", encoding="utf-8")


def load_registry() -> list:
    reg_path = get_afw_home() / "apps.json"
    if reg_path.is_file():
        try:
            return json.loads(reg_path.read_text(encoding="utf-8"))
        except Exception:
            pass
    return []


def save_registry(apps: list) -> None:
    (get_afw_home() / "apps.json").write_text(json.dumps(apps, indent=2), encoding="utf-8")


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
            # Best-effort package name extraction from UTF-16LE string pool in AndroidManifest.xml
            if has_manifest:
                raw = zf.read("AndroidManifest.xml")
                utf16_matches = re.findall(
                    rb"(?:[a-z]\x00[a-z0-9_]\x00(?:\.\x00[a-z][a-z0-9_]*){1,4})",
                    raw,
                )
                for m in utf16_matches:
                    try:
                        cand = m.decode("utf-16le", errors="ignore")
                        if "." in cand and not cand.startswith("android.") and len(cand) >= 5:
                            info["pkg"] = cand
                            break
                    except Exception:
                        pass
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
    apps_dir = get_afw_home() / "apps" / app_id
    apps_dir.mkdir(parents=True, exist_ok=True)
    dst = apps_dir / src.name
    if src != dst:
        shutil.copy2(src, dst)

    apps = [a for a in load_registry() if a.get("id") != app_id]
    entry = {
        "id": app_id,
        "name": name,
        "pkg": pkg,
        "apk_path": str(dst),
    }
    apps.append(entry)
    save_registry(apps)
    return entry


def uninstall_app(app_id: str) -> bool:
    apps = load_registry()
    kept = [a for a in apps if a.get("id") != app_id]
    if len(kept) == len(apps):
        return False
    save_registry(kept)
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
        if not pkgs:
            raise RuntimeError(f"No downloadable package found on F-Droid for {pkg}")
        ver = pkgs[0]["versionCode"]
    return f"https://f-droid.org/repo/{pkg}_{ver}.apk"


def install_from_store(item: dict, progress_cb=None) -> dict:
    pkg = item["fdroid"]
    if progress_cb:
        progress_cb(f"Resolving {item['name']} on F-Droid...")
    url = fetch_fdroid_apk_url(pkg)
    if progress_cb:
        progress_cb(f"Downloading {pkg}...")
    with tempfile.TemporaryDirectory() as td:
        tmp_apk = Path(td) / f"{pkg}.apk"
        req = urllib.request.Request(url, headers={"User-Agent": "AndroidForWindows/0.5"})
        with urllib.request.urlopen(req, timeout=120) as resp, open(tmp_apk, "wb") as out:
            shutil.copyfileobj(resp, out)
        if progress_cb:
            progress_cb(f"Installing {item['name']}...")
        return install_local_apk(str(tmp_apk), display_name=item["name"], pkg_hint=pkg)


def launch_apk(apk_path: str) -> subprocess.Popen:
    root = get_install_root()
    cfg = load_config()
    save_config(cfg)  # ensure gps.txt is up to date
    loader = root / "afw-loader.exe"
    w = str(int(cfg.get("width", 420)))
    h = str(int(cfg.get("height", 740)))
    if loader.is_file():
        cmd = [str(loader), "--apk", str(apk_path), f"--runtime-dir={root}", f"--width={w}", f"--height={h}"]
    else:
        cmd = [str(root / "run_apk.bat"), str(apk_path), f"--width={w}", f"--height={h}"]
    return subprocess.Popen(cmd, cwd=str(root))


def register_apk_association() -> tuple:
    """Register .apk/.apks/.xapk in HKCU\\Software\\Classes (no admin required)."""
    if os.name != "nt":
        return False, "File association is only supported on Windows."
    try:
        import winreg
        root = get_install_root()
        run_bat = str(root / "run_apk.bat")
        prog_id = "AndroidForWindows.APK"
        with winreg.CreateKey(winreg.HKEY_CURRENT_USER, rf"Software\Classes\{prog_id}") as k:
            winreg.SetValueEx(k, "", 0, winreg.REG_SZ, "Android Package (Android for Windows)")
        with winreg.CreateKey(winreg.HKEY_CURRENT_USER, rf"Software\Classes\{prog_id}\shell\open\command") as k:
            winreg.SetValueEx(k, "", 0, winreg.REG_SZ, f'"{run_bat}" "%1"')
        for ext in (".apk", ".apks", ".xapk"):
            with winreg.CreateKey(winreg.HKEY_CURRENT_USER, rf"Software\Classes\{ext}") as k:
                winreg.SetValueEx(k, "", 0, winreg.REG_SZ, prog_id)
        return True, "Associated .apk, .apks, and .xapk with Android for Windows."
    except Exception as e:
        return False, str(e)


def run_self_test() -> int:
    """Automated headless self-test for CI verification."""
    with tempfile.TemporaryDirectory() as td:
        os.environ["AFW_HOME"] = td
        # 1. Config & gps.txt write
        cfg = load_config()
        cfg["lat"] = 31.7683
        cfg["lon"] = 35.2137
        cfg["width"] = 480
        cfg["height"] = 854
        save_config(cfg)
        gps_txt = (Path(td) / "gps.txt").read_text(encoding="utf-8").strip()
        assert gps_txt.startswith("31.768300,35.213700,"), f"bad gps.txt: {gps_txt}"

        # 2. Build a minimal synthetic APK and install/list/uninstall it
        fake_apk = Path(td) / "demo_test.apk"
        with zipfile.ZipFile(fake_apk, "w") as zf:
            zf.writestr("AndroidManifest.xml", b"dummy")
            zf.writestr("classes.dex", b"dex\n035\x00")
        entry = install_local_apk(str(fake_apk), display_name="Demo App", pkg_hint="com.example.demo")
        assert entry["id"] == "com.example.demo"
        assert Path(entry["apk_path"]).is_file()
        assert len(load_registry()) == 1

        # 3. Verify store catalog includes Aurora Store, F-Droid, and navigation apps
        ids = {i["id"] for i in STORE_CATALOG}
        assert "aurora_store" in ids and "fdroid" in ids and "osmand" in ids and "opencalculator" in ids

        # 4. Uninstall cleanly
        assert uninstall_app("com.example.demo") is True
        assert len(load_registry()) == 0
        assert not (Path(td) / "apps" / "com.example.demo").exists()

    print("afw_manager self-test: PASS (config, gps.txt, install/list/uninstall, store catalog)")
    return 0


def run_gui() -> int:
    import tkinter as tk
    from tkinter import filedialog, messagebox, ttk

    root = tk.Tk()
    root.title(f"{AFW_APP_NAME} — App Launcher & Store")
    root.geometry("820x600")
    root.minsize(720, 520)

    style = ttk.Style()
    try:
        style.theme_use("clam")
    except Exception:
        pass

    status_var = tk.StringVar(value="Ready — Zero-VM Android 14 ART Runtime on Windows")
    install_root = get_install_root()
    rt_ok = (install_root / "runtime" / "libc.so").is_file()

    # Header bar
    hdr = ttk.Frame(root, padding=10)
    hdr.pack(fill="x")
    ttk.Label(hdr, text=AFW_APP_NAME, font=("Segoe UI", 16, "bold")).pack(side="left")
    rt_label = ttk.Label(
        hdr,
        text="Runtime: Ready (Android 14 ART)" if rt_ok else "Runtime: Not Installed (Click Setup)",
        foreground="#16A34A" if rt_ok else "#DC2626",
    )
    rt_label.pack(side="right")

    nb = ttk.Notebook(root)
    nb.pack(fill="both", expand=True, padx=10, pady=(0, 6))

    # --- Tab 1: Installed Apps ---
    tab_apps = ttk.Frame(nb, padding=10)
    nb.add(tab_apps, text="Installed Apps")

    btn_bar = ttk.Frame(tab_apps)
    btn_bar.pack(fill="x", pady=(0, 8))

    apps_tree = ttk.Treeview(tab_apps, columns=("pkg", "path"), show="tree headings", height=16)
    apps_tree.heading("#0", text="App Name")
    apps_tree.heading("pkg", text="Package")
    apps_tree.heading("path", text="APK Location")
    apps_tree.column("#0", width=220)
    apps_tree.column("pkg", width=230)
    apps_tree.column("path", width=320)
    apps_tree.pack(fill="both", expand=True)

    def refresh_apps():
        for row in apps_tree.get_children():
            apps_tree.delete(row)
        for a in load_registry():
            apps_tree.insert("", "end", iid=a["id"], text=a["name"], values=(a["pkg"], a["apk_path"]))

    def on_install_apk():
        p = filedialog.askopenfilename(
            title="Select Android APK / APKS / XAPK",
            filetypes=[("Android Packages", "*.apk *.apks *.xapk"), ("All Files", "*.*")],
        )
        if not p:
            return
        try:
            entry = install_local_apk(p)
            refresh_apps()
            status_var.set(f"Installed {entry['name']} ({entry['pkg']})")
        except Exception as e:
            messagebox.showerror("Install Failed", str(e))

    def on_launch_selected():
        sel = apps_tree.selection()
        if not sel:
            messagebox.showinfo("Launch", "Select an installed app first.")
            return
        app_id = sel[0]
        for a in load_registry():
            if a["id"] == app_id:
                try:
                    launch_apk(a["apk_path"])
                    status_var.set(f"Launched {a['name']}...")
                except Exception as e:
                    messagebox.showerror("Launch Failed", str(e))
                return

    def on_uninstall_selected():
        sel = apps_tree.selection()
        if not sel:
            return
        app_id = sel[0]
        if messagebox.askyesno("Uninstall", f"Remove {app_id} and its APK?"):
            uninstall_app(app_id)
            refresh_apps()
            status_var.set(f"Uninstalled {app_id}")

    ttk.Button(btn_bar, text="+ Install Local APK...", command=on_install_apk).pack(side="left", padx=(0, 6))
    ttk.Button(btn_bar, text="Launch App", command=on_launch_selected).pack(side="left", padx=(0, 6))
    ttk.Button(btn_bar, text="Uninstall", command=on_uninstall_selected).pack(side="left")
    apps_tree.bind("<Double-1>", lambda _e: on_launch_selected())
    refresh_apps()

    # --- Tab 2: Open App Store (Aurora Store / F-Droid) ---
    tab_store = ttk.Frame(nb, padding=10)
    nb.add(tab_store, text="App Store (Play / F-Droid)")

    ttk.Label(
        tab_store,
        text="Install Aurora Store to browse & download official Google Play APKs, or install open-source apps directly:",
        wraplength=760,
    ).pack(anchor="w", pady=(0, 8))

    store_tree = ttk.Treeview(tab_store, columns=("cat", "desc"), show="tree headings", height=15)
    store_tree.heading("#0", text="App")
    store_tree.heading("cat", text="Category")
    store_tree.heading("desc", text="Description")
    store_tree.column("#0", width=220)
    store_tree.column("cat", width=110)
    store_tree.column("desc", width=440)
    store_tree.pack(fill="both", expand=True)

    for item in STORE_CATALOG:
        store_tree.insert("", "end", iid=item["id"], text=item["name"], values=(item["category"], item["desc"]))

    def on_store_install():
        sel = store_tree.selection()
        if not sel:
            messagebox.showinfo("App Store", "Select an app to download & install.")
            return
        item = next((i for i in STORE_CATALOG if i["id"] == sel[0]), None)
        if not item:
            return

        def worker():
            try:
                entry = install_from_store(item, progress_cb=lambda m: root.after(0, status_var.set, m))
                root.after(0, refresh_apps)
                root.after(0, status_var.set, f"Installed {entry['name']}! Switch to Installed Apps to launch.")
            except Exception as e:
                root.after(0, status_var.set, f"Download failed: {e}")
                root.after(0, messagebox.showerror, "Store Download Failed", str(e))

        threading.Thread(target=worker, daemon=True).start()

    store_btns = ttk.Frame(tab_store)
    store_btns.pack(fill="x", pady=(8, 0))
    ttk.Button(store_btns, text="Download & Install Selected", command=on_store_install).pack(side="left")
    store_tree.bind("<Double-1>", lambda _e: on_store_install())

    # --- Tab 3: Hardware & Settings ---
    tab_set = ttk.Frame(nb, padding=12)
    nb.add(tab_set, text="Hardware & Settings")
    cfg = load_config()

    ttk.Label(tab_set, text="Window Size Preset:", font=("Segoe UI", 10, "bold")).grid(row=0, column=0, sticky="w", pady=4)
    size_var = tk.StringVar(value=f"Phone (420x740)")
    for k, (pw, ph) in WINDOW_PRESETS.items():
        if pw == cfg.get("width") and ph == cfg.get("height"):
            size_var.set(k)
    ttk.Combobox(tab_set, textvariable=size_var, values=list(WINDOW_PRESETS.keys()), state="readonly", width=30).grid(
        row=0, column=1, sticky="w", padx=8, pady=4
    )

    ttk.Label(tab_set, text="GPS Location (for Waze / Maps):", font=("Segoe UI", 10, "bold")).grid(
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
            new_cfg = {
                "width": w,
                "height": h,
                "lat": float(lat_var.get()),
                "lon": float(lon_var.get()),
            }
            save_config(new_cfg)
            status_var.set(f"Saved settings ({w}x{h}, GPS {new_cfg['lat']:.4f}, {new_cfg['lon']:.4f})")
        except Exception as e:
            messagebox.showerror("Invalid Settings", str(e))

    def on_setup_runtime():
        setup_bat = install_root / "setup_runtime.bat"
        if setup_bat.is_file():
            subprocess.Popen(["cmd", "/c", str(setup_bat)], cwd=str(install_root))
            status_var.set("Launched setup_runtime.bat in a terminal window...")
        else:
            messagebox.showinfo("Setup", "Run: python tools/fetch_bionic.py runtime --art-full")

    def on_associate():
        ok, msg = register_apk_association()
        status_var.set(msg)
        if not ok:
            messagebox.showerror("Association", msg)

    act_fr = ttk.Frame(tab_set)
    act_fr.grid(row=3, column=0, columnspan=2, sticky="w", pady=12)
    ttk.Button(act_fr, text="Save Settings", command=on_save_settings).pack(side="left", padx=(0, 8))
    ttk.Button(act_fr, text="Associate .apk Files on Windows", command=on_associate).pack(side="left", padx=(0, 8))
    ttk.Button(act_fr, text="Setup / Repair Android 14 Runtime", command=on_setup_runtime).pack(side="left")

    hw_info = (
        "Enabled Windows Hardware Bridges:\n"
        "  • Audio Output: WinMM / Media Foundation PCM\n"
        "  • Microphone Input: WinMM waveIn (AudioRecord & MediaRecorder)\n"
        "  • Input: Multi-Touch (WM_POINTER), Mouse + Scroll Wheel, Right-Click=Back, Full Unicode/Hebrew Keyboard\n"
        "  • Files & Clipboard: Native Win32 File Picker (ACTION_OPEN_DOCUMENT) & Windows Clipboard\n"
        "  • GPS / Location: LocationManager backed by gps.txt / AFW_GPS"
    )
    ttk.Label(tab_set, text=hw_info, justify="left", foreground="#475569").grid(
        row=4, column=0, columnspan=2, sticky="w", pady=(12, 0)
    )

    # Status bar
    ttk.Label(root, textvariable=status_var, relief="sunken", anchor="w", padding=(8, 4)).pack(fill="x", side="bottom")
    root.mainloop()
    return 0


def main() -> int:
    args = sys.argv[1:]
    if "--self-test" in args:
        return run_self_test()
    if "--list" in args:
        for a in load_registry():
            print(f"{a['name']} ({a['pkg']}) -> {a['apk_path']}")
        return 0
    if "--install" in args:
        idx = args.index("--install")
        if idx + 1 >= len(args):
            print("Usage: afw_manager.py --install <app.apk>", file=sys.stderr)
            return 2
        entry = install_local_apk(args[idx + 1])
        print(f"Installed: {entry['name']} ({entry['pkg']}) -> {entry['apk_path']}")
        return 0
    if "--associate" in args:
        ok, msg = register_apk_association()
        print(msg)
        return 0 if ok else 1
    return run_gui()


if __name__ == "__main__":
    sys.exit(main())
