"""Independent display diagnostics. Run from the repo root with the built Windows runtime."""
import os
from pathlib import Path
import runpy
import tempfile

probe = runpy.run_path(str(Path(__file__).with_name("probe_real_apks.py")))


def run(name, apk, label, seconds, events):
    with tempfile.TemporaryDirectory(dir="out") as tmp:
        path = Path(tmp)
        local = path / "probe.apk"
        os.link(apk, local)
        bmp = str(path / "frame.bmp")
        cmd = [os.path.join("out", "afw-loader.exe"), "--apk", str(local),
               "--runtime-dir=out", "--headless", "--crash-veh",
               "--screenshot=" + bmp, f"--watchdog={seconds + 35}",
               *events, f"--auto-exit={seconds * 1000}"]
        result = probe["run_probe_cmd"](label, cmd, bmp, str(path / "frame.png"),
                                        timeout=seconds + 50)
        lines = [s for s in result["stdout"].splitlines() if s.startswith("[afw] frame_profile ")]
        metrics = result["metrics"]
        if (len(lines) != 1 or metrics.get("frames", 0) < 1 or
                metrics.get("elapsed_ms", 0) < seconds * 1000 - 100 or
                not result["bmp_ok"] or result["rc"] != 0):
            raise RuntimeError(f"{label}: incomplete diagnostic")
        print(f"DISPLAY {name} {label} {seconds}s idle_ms={metrics.get('idle_wall_ms', 'NA')} "
              f"idle_pct={metrics.get('idle_cpu_pct', 'NA')} {lines[0]}", flush=True)
        return result


def main():
    os.environ["AFW_FRAME_PROFILE"] = "1"
    urls = dict(probe["APPS"])
    failures = []
    for name in ("newpipe", "fossify_clock", "game_2048"):
        try:
            with tempfile.TemporaryDirectory(dir="out") as tmp:
                apk = str(Path(tmp) / "source.apk")
                probe["download_with_timeout"](probe["resolve_url"](urls[name]), apk)
                if name == "game_2048":
                    clicks = ["--inject-click=35,710", "--inject-click=210,610"]
                    swipes = ["--inject-swipe=90,420,330,420", "--inject-swipe=210,280,210,560"]
                    board = run(name, apk, "board", 10, clicks)
                    for duration in (10, 30, 60):
                        moved = run(name, apk, "swipe", duration, clicks + swipes)
                        diff = probe["pixel_diff_pct"](board["pixels"], moved["pixels"])
                        ok, reasons = probe["evaluate_functional"](name, [board, moved], {"swipe_diff_pct": diff})
                        print(f"DISPLAY swipe_diff_pct={diff:.3f} functional={ok} reasons={reasons}")
                        if not ok:
                            failures.append((name, duration, reasons))
                else:
                    result = run(name, apk, "cold", 10, [])
                    ok, reasons = probe["evaluate_functional"](name, [result], {})
                    if not ok:
                        failures.append((name, reasons))
        except Exception as exc:
            failures.append((name, str(exc)))
    if failures:
        raise SystemExit(f"Display diagnostics incomplete: {failures}")


if __name__ == "__main__":
    main()
