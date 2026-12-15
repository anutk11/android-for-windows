#!/usr/bin/env python3
"""
Cross-platform (Win32 native + Linux /proc) process-tree & memory profiler
for Stage 3 AFW Performance Benchmark Lab.

Design invariants:
  - Walks the ENTIRE process tree (root PID + descendants + optional named helper daemons)
    so memory/CPU can never be hidden in uncounted helper processes.
  - On Windows, uses GetProcessMemoryInfo (PROCESS_MEMORY_COUNTERS_EX),
    QueryWorkingSetEx (Private Working Set vs Shared Working Set without double-counting),
    GetProcessTimes, GetProcessHandleCount, GetProcessIoCounters, and Toolhelp32.
  - Never fabricates metrics: unavailable counters (e.g. GPU memory on headless runners)
    are explicitly returned as None.
"""
from __future__ import annotations

import ctypes
import math
import os
import platform
import subprocess
import time
from typing import Any

IS_WINDOWS = os.name == "nt"


def capture_hardware_fingerprint() -> dict[str, Any]:
    fp: dict[str, Any] = {
        "os": platform.system(),
        "os_release": platform.release(),
        "os_version": platform.version(),
        "machine": platform.machine(),
        "cpu_count_logical": os.cpu_count() or 1,
        "cpu_model": platform.processor() or "unknown",
        "total_ram_mb": None,
        "gpu_name": None,
    }
    if IS_WINDOWS:
        try:
            class MEMORYSTATUSEX(ctypes.Structure):
                _fields_ = [
                    ("dwLength", ctypes.c_uint32),
                    ("dwMemoryLoad", ctypes.c_uint32),
                    ("ullTotalPhys", ctypes.c_uint64),
                    ("ullAvailPhys", ctypes.c_uint64),
                    ("ullTotalPageFile", ctypes.c_uint64),
                    ("ullAvailPageFile", ctypes.c_uint64),
                    ("ullTotalVirtual", ctypes.c_uint64),
                    ("ullAvailVirtual", ctypes.c_uint64),
                    ("ullAvailExtendedVirtual", ctypes.c_uint64),
                ]

            st = MEMORYSTATUSEX()
            st.dwLength = ctypes.sizeof(MEMORYSTATUSEX)
            if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(st)):
                fp["total_ram_mb"] = round(st.ullTotalPhys / (1024 * 1024), 1)
        except Exception:
            pass
        try:
            r = subprocess.run(
                [
                    "powershell",
                    "-NoProfile",
                    "-Command",
                    "(Get-CimInstance Win32_Processor | Select-Object -First 1 -ExpandProperty Name); "
                    "'---'; "
                    "(Get-CimInstance Win32_VideoController | Select-Object -ExpandProperty Name) -join '; '",
                ],
                capture_output=True,
                text=True,
                timeout=8,
            )
            if r.returncode == 0 and "---" in r.stdout:
                cpu_s, gpu_s = r.stdout.split("---", 1)
                if cpu_s.strip():
                    fp["cpu_model"] = cpu_s.strip()
                if gpu_s.strip():
                    fp["gpu_name"] = gpu_s.strip()
        except Exception:
            pass
    else:
        try:
            with open("/proc/meminfo", "r", encoding="utf-8") as f:
                for line in f:
                    if line.startswith("MemTotal:"):
                        kb = int(line.split()[1])
                        fp["total_ram_mb"] = round(kb / 1024.0, 1)
                        break
        except OSError:
            pass
        try:
            with open("/proc/cpuinfo", "r", encoding="utf-8") as f:
                for line in f:
                    if line.startswith("model name"):
                        fp["cpu_model"] = line.split(":", 1)[1].strip()
                        break
        except OSError:
            pass
    return fp


def _win_snapshot_processes() -> list[dict[str, Any]]:
    """Return all active Windows processes via CreateToolhelp32Snapshot."""
    TH32CS_SNAPPROCESS = 0x00000002
    INVALID_HANDLE_VALUE = ctypes.c_void_p(-1).value

    class PROCESSENTRY32W(ctypes.Structure):
        _fields_ = [
            ("dwSize", ctypes.c_uint32),
            ("cntUsage", ctypes.c_uint32),
            ("th32ProcessID", ctypes.c_uint32),
            ("th32DefaultHeapID", ctypes.c_size_t),
            ("th32ModuleID", ctypes.c_uint32),
            ("cntThreads", ctypes.c_uint32),
            ("th32ParentProcessID", ctypes.c_uint32),
            ("pcPriClassBase", ctypes.c_long),
            ("dwFlags", ctypes.c_uint32),
            ("szExeFile", ctypes.c_wchar * 260),
        ]

    k32 = ctypes.windll.kernel32
    k32.CreateToolhelp32Snapshot.argtypes = [ctypes.c_uint32, ctypes.c_uint32]
    k32.CreateToolhelp32Snapshot.restype = ctypes.c_void_p
    k32.Process32FirstW.argtypes = [ctypes.c_void_p, ctypes.POINTER(PROCESSENTRY32W)]
    k32.Process32FirstW.restype = ctypes.c_int
    k32.Process32NextW.argtypes = [ctypes.c_void_p, ctypes.POINTER(PROCESSENTRY32W)]
    k32.Process32NextW.restype = ctypes.c_int
    k32.CloseHandle.argtypes = [ctypes.c_void_p]

    snap = k32.CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0)
    if not snap or snap == INVALID_HANDLE_VALUE:
        return []
    procs = []
    try:
        pe = PROCESSENTRY32W()
        pe.dwSize = ctypes.sizeof(PROCESSENTRY32W)
        if k32.Process32FirstW(snap, ctypes.byref(pe)):
            while True:
                procs.append(
                    {
                        "pid": int(pe.th32ProcessID),
                        "ppid": int(pe.th32ParentProcessID),
                        "threads": int(pe.cntThreads),
                        "exe": pe.szExeFile.lower(),
                    }
                )
                if not k32.Process32NextW(snap, ctypes.byref(pe)):
                    break
    finally:
        k32.CloseHandle(snap)
    return procs


def _linux_snapshot_processes() -> list[dict[str, Any]]:
    procs = []
    for entry in os.listdir("/proc"):
        if not entry.isdigit():
            continue
        pid = int(entry)
        try:
            with open(f"/proc/{pid}/status", "r", encoding="utf-8", errors="replace") as f:
                name, ppid, threads = "", 0, 1
                for line in f:
                    if line.startswith("Name:"):
                        name = line.split(":", 1)[1].strip().lower()
                    elif line.startswith("PPid:"):
                        ppid = int(line.split(":", 1)[1].strip())
                    elif line.startswith("Threads:"):
                        threads = int(line.split(":", 1)[1].strip())
                procs.append({"pid": pid, "ppid": ppid, "threads": threads, "exe": name})
        except OSError:
            continue
    return procs


def enumerate_process_tree(
    root_pids: list[int],
    extra_helper_names: tuple[str, ...] = (),
) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    """
    Walk descendants of root_pids plus any matching helper daemon process names.
    Returns (primary_tree_procs, external_helper_procs).
    """
    snap = _win_snapshot_processes() if IS_WINDOWS else _linux_snapshot_processes()
    by_pid = {p["pid"]: p for p in snap}
    children: dict[int, list[int]] = {}
    for p in snap:
        children.setdefault(p["ppid"], []).append(p["pid"])

    tree_pids: set[int] = set()
    queue = [pid for pid in root_pids if pid in by_pid]
    while queue:
        cur = queue.pop(0)
        if cur in tree_pids:
            continue
        tree_pids.add(cur)
        for ch in children.get(cur, []):
            if ch not in tree_pids:
                queue.append(ch)

    helper_names = {h.lower() for h in extra_helper_names}
    helpers = [
        p
        for p in snap
        if p["pid"] not in tree_pids and p["exe"] in helper_names
    ]
    tree = [by_pid[pid] for pid in sorted(tree_pids)]
    return tree, helpers


def _win_sample_single_pid(pid: int, threads_hint: int) -> dict[str, Any] | None:
    PROCESS_QUERY_INFORMATION = 0x0400
    PROCESS_VM_READ = 0x0010
    PROCESS_QUERY_LIMITED_INFORMATION = 0x1000

    class PROCESS_MEMORY_COUNTERS_EX(ctypes.Structure):
        _fields_ = [
            ("cb", ctypes.c_uint32),
            ("PageFaultCount", ctypes.c_uint32),
            ("PeakWorkingSetSize", ctypes.c_size_t),
            ("WorkingSetSize", ctypes.c_size_t),
            ("QuotaPeakPagedPoolUsage", ctypes.c_size_t),
            ("QuotaPagedPoolUsage", ctypes.c_size_t),
            ("QuotaPeakNonPagedPoolUsage", ctypes.c_size_t),
            ("QuotaNonPagedPoolUsage", ctypes.c_size_t),
            ("PagefileUsage", ctypes.c_size_t),
            ("PeakPagefileUsage", ctypes.c_size_t),
            ("PrivateUsage", ctypes.c_size_t),
        ]

    class FILETIME(ctypes.Structure):
        _fields_ = [("dwLowDateTime", ctypes.c_uint32), ("dwHighDateTime", ctypes.c_uint32)]

    class IO_COUNTERS(ctypes.Structure):
        _fields_ = [
            ("ReadOperationCount", ctypes.c_uint64),
            ("WriteOperationCount", ctypes.c_uint64),
            ("OtherOperationCount", ctypes.c_uint64),
            ("ReadTransferCount", ctypes.c_uint64),
            ("WriteTransferCount", ctypes.c_uint64),
            ("OtherTransferCount", ctypes.c_uint64),
        ]

    k32 = ctypes.windll.kernel32
    psapi = ctypes.windll.psapi
    k32.OpenProcess.argtypes = [ctypes.c_uint32, ctypes.c_int, ctypes.c_uint32]
    k32.OpenProcess.restype = ctypes.c_void_p
    k32.CloseHandle.argtypes = [ctypes.c_void_p]

    h = k32.OpenProcess(PROCESS_QUERY_INFORMATION | PROCESS_VM_READ, 0, pid)
    if not h:
        h = k32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, pid)
    if not h:
        return None
    try:
        pmc = PROCESS_MEMORY_COUNTERS_EX()
        pmc.cb = ctypes.sizeof(PROCESS_MEMORY_COUNTERS_EX)
        psapi.GetProcessMemoryInfo.argtypes = [
            ctypes.c_void_p,
            ctypes.POINTER(PROCESS_MEMORY_COUNTERS_EX),
            ctypes.c_uint32,
        ]
        psapi.GetProcessMemoryInfo.restype = ctypes.c_int
        if not psapi.GetProcessMemoryInfo(h, ctypes.byref(pmc), pmc.cb):
            return None

        # QueryWorkingSet for exact Private Working Set vs Shared Working Set
        private_ws_kb = None
        shared_ws_kb = None
        try:
            psapi.QueryWorkingSet.argtypes = [ctypes.c_void_p, ctypes.c_void_p, ctypes.c_uint32]
            psapi.QueryWorkingSet.restype = ctypes.c_int
            # Start with working set page count * 2 + 4096 slack
            est_pages = max(4096, int(pmc.WorkingSetSize // 4096) * 2 + 4096)
            for _ in range(3):
                arr = (ctypes.c_size_t * (est_pages + 1))()
                cb = ctypes.sizeof(arr)
                if psapi.QueryWorkingSet(h, ctypes.byref(arr), cb):
                    n_entries = int(arr[0])
                    n_shared = 0
                    n_priv = 0
                    # PSAPI_WORKING_SET_BLOCK bit 8 = Shared (1 bit) on x64/x86
                    for i in range(1, min(n_entries + 1, est_pages + 1)):
                        if (int(arr[i]) >> 8) & 1:
                            n_shared += 1
                        else:
                            n_priv += 1
                    private_ws_kb = n_priv * 4.0
                    shared_ws_kb = n_shared * 4.0
                    break
                est_pages = max(est_pages * 2, int(arr[0]) + 4096)
        except Exception:
            pass

        ft_c, ft_e, ft_k, ft_u = FILETIME(), FILETIME(), FILETIME(), FILETIME()
        k32.GetProcessTimes.argtypes = [
            ctypes.c_void_p,
            ctypes.POINTER(FILETIME),
            ctypes.POINTER(FILETIME),
            ctypes.POINTER(FILETIME),
            ctypes.POINTER(FILETIME),
        ]
        k32.GetProcessTimes.restype = ctypes.c_int
        cpu_k_ms, cpu_u_ms = 0.0, 0.0
        if k32.GetProcessTimes(h, ctypes.byref(ft_c), ctypes.byref(ft_e), ctypes.byref(ft_k), ctypes.byref(ft_u)):
            cpu_k_ms = ((ft_k.dwHighDateTime << 32) | ft_k.dwLowDateTime) / 10000.0
            cpu_u_ms = ((ft_u.dwHighDateTime << 32) | ft_u.dwLowDateTime) / 10000.0

        handles = ctypes.c_uint32(0)
        k32.GetProcessHandleCount.argtypes = [ctypes.c_void_p, ctypes.POINTER(ctypes.c_uint32)]
        k32.GetProcessHandleCount.restype = ctypes.c_int
        k32.GetProcessHandleCount(h, ctypes.byref(handles))

        ioc = IO_COUNTERS()
        k32.GetProcessIoCounters.argtypes = [ctypes.c_void_p, ctypes.POINTER(IO_COUNTERS)]
        k32.GetProcessIoCounters.restype = ctypes.c_int
        io_ok = bool(k32.GetProcessIoCounters(h, ctypes.byref(ioc)))

        ws_kb = pmc.WorkingSetSize / 1024.0
        if private_ws_kb is None:
            # Conservative fallback only if QueryWorkingSet denied
            private_ws_kb = min(ws_kb, pmc.PrivateUsage / 1024.0)
            shared_ws_kb = max(0.0, ws_kb - private_ws_kb)

        return {
            "pid": pid,
            "private_bytes_kb": pmc.PrivateUsage / 1024.0,
            "commit_kb": pmc.PagefileUsage / 1024.0,
            "working_set_kb": ws_kb,
            "peak_working_set_kb": pmc.PeakWorkingSetSize / 1024.0,
            "private_working_set_kb": private_ws_kb,
            "shared_working_set_kb": shared_ws_kb,
            "cpu_kernel_ms": cpu_k_ms,
            "cpu_user_ms": cpu_u_ms,
            "threads": threads_hint,
            "handles": int(handles.value),
            "io_read_ops": int(ioc.ReadOperationCount) if io_ok else 0,
            "io_write_ops": int(ioc.WriteOperationCount) if io_ok else 0,
            "io_read_bytes": int(ioc.ReadTransferCount) if io_ok else 0,
            "io_write_bytes": int(ioc.WriteTransferCount) if io_ok else 0,
        }
    finally:
        k32.CloseHandle(h)


def _linux_sample_single_pid(pid: int, threads_hint: int) -> dict[str, Any] | None:
    try:
        rss_kb, peak_rss_kb, anon_kb, file_kb, vm_data_kb = 0.0, 0.0, 0.0, 0.0, 0.0
        with open(f"/proc/{pid}/status", "r", encoding="utf-8", errors="replace") as f:
            for line in f:
                if line.startswith("VmRSS:"):
                    rss_kb = float(line.split()[1])
                elif line.startswith("VmHWM:"):
                    peak_rss_kb = float(line.split()[1])
                elif line.startswith("RssAnon:"):
                    anon_kb = float(line.split()[1])
                elif line.startswith("RssFile:"):
                    file_kb = float(line.split()[1])
                elif line.startswith("VmData:"):
                    vm_data_kb = float(line.split()[1])
        priv_ws_kb = anon_kb
        shared_ws_kb = file_kb
        try:
            with open(f"/proc/{pid}/smaps_rollup", "r", encoding="utf-8", errors="replace") as sf:
                pc = pd = sc = sd = 0.0
                for line in sf:
                    if line.startswith("Private_Clean:"):
                        pc = float(line.split()[1])
                    elif line.startswith("Private_Dirty:"):
                        pd = float(line.split()[1])
                    elif line.startswith("Shared_Clean:"):
                        sc = float(line.split()[1])
                    elif line.startswith("Shared_Dirty:"):
                        sd = float(line.split()[1])
                if (pc + pd + sc + sd) > 0:
                    priv_ws_kb = pc + pd
                    shared_ws_kb = sc + sd
        except OSError:
            pass

        clk = os.sysconf(os.sysconf_names["SC_CLK_TCK"])
        cpu_u_ms, cpu_k_ms = 0.0, 0.0
        with open(f"/proc/{pid}/stat", "r", encoding="utf-8", errors="replace") as stf:
            raw = stf.read()
            rparen = raw.rfind(")")
            fields = raw[rparen + 2 :].split()
            cpu_u_ms = (int(fields[11]) * 1000.0) / clk
            cpu_k_ms = (int(fields[12]) * 1000.0) / clk

        handles = 0
        try:
            handles = len(os.listdir(f"/proc/{pid}/fd"))
        except OSError:
            pass

        r_ops = w_ops = r_bytes = w_bytes = 0
        try:
            with open(f"/proc/{pid}/io", "r", encoding="utf-8", errors="replace") as iof:
                for line in iof:
                    if line.startswith("syscr:"):
                        r_ops = int(line.split()[1])
                    elif line.startswith("syscw:"):
                        w_ops = int(line.split()[1])
                    elif line.startswith("read_bytes:"):
                        r_bytes = int(line.split()[1])
                    elif line.startswith("write_bytes:"):
                        w_bytes = int(line.split()[1])
        except OSError:
            pass

        return {
            "pid": pid,
            "private_bytes_kb": max(priv_ws_kb, vm_data_kb),
            "commit_kb": max(priv_ws_kb, vm_data_kb),
            "working_set_kb": rss_kb,
            "peak_working_set_kb": max(peak_rss_kb, rss_kb),
            "private_working_set_kb": priv_ws_kb,
            "shared_working_set_kb": shared_ws_kb,
            "cpu_kernel_ms": cpu_k_ms,
            "cpu_user_ms": cpu_u_ms,
            "threads": threads_hint,
            "handles": handles,
            "io_read_ops": r_ops,
            "io_write_ops": w_ops,
            "io_read_bytes": r_bytes,
            "io_write_bytes": w_bytes,
        }
    except OSError:
        return None


def sample_process_tree(
    root_pids: list[int],
    extra_helper_names: tuple[str, ...] = (),
) -> dict[str, Any]:
    """
    Sample memory, CPU, thread/handle counts, and Disk I/O across root_pids,
    all descendants, and external runtime helper daemons WITHOUT double-counting
    shared pages across same-runtime processes.
    """
    ts = time.monotonic()
    tree_procs, helper_procs = enumerate_process_tree(root_pids, extra_helper_names)
    sampler = _win_sample_single_pid if IS_WINDOWS else _linux_sample_single_pid

    primary_samples = []
    for p in tree_procs:
        s = sampler(p["pid"], p["threads"])
        if s:
            s["exe"] = p["exe"]
            s["is_helper"] = p["pid"] not in root_pids
            primary_samples.append(s)

    helper_samples = []
    for p in helper_procs:
        s = sampler(p["pid"], p["threads"])
        if s:
            s["exe"] = p["exe"]
            s["is_helper"] = True
            helper_samples.append(s)

    all_samples = primary_samples + helper_samples
    if not all_samples:
        return {
            "timestamp_s": ts,
            "process_count": 0,
            "helper_process_count": 0,
            "private_bytes_mb": 0.0,
            "commit_mb": 0.0,
            "private_working_set_mb": 0.0,
            "total_working_set_raw_mb": 0.0,
            "shared_pages_max_mb": 0.0,
            "dedup_working_set_mb": 0.0,
            "peak_working_set_mb": 0.0,
            "helper_private_bytes_mb": 0.0,
            "helper_private_ws_mb": 0.0,
            "gpu_memory_mb": None,
            "cpu_total_ms": 0.0,
            "cpu_kernel_ms": 0.0,
            "cpu_user_ms": 0.0,
            "threads": 0,
            "handles": 0,
            "io_read_ops": 0,
            "io_write_ops": 0,
            "io_read_bytes": 0,
            "io_write_bytes": 0,
            "pids": [],
        }

    priv_bytes_kb = sum(s["private_bytes_kb"] for s in all_samples)
    commit_kb = sum(s["commit_kb"] for s in all_samples)
    priv_ws_kb = sum(s["private_working_set_kb"] for s in all_samples)
    raw_ws_kb = sum(s["working_set_kb"] for s in all_samples)
    # Deduplicate shared pages: shared DLLs/runtime pages resident across N instances
    # of the same runtime occupy physical RAM once, not N times.
    shared_max_kb = max((s["shared_working_set_kb"] for s in all_samples), default=0.0)
    dedup_ws_kb = priv_ws_kb + shared_max_kb
    peak_ws_kb = sum(s["peak_working_set_kb"] for s in all_samples)

    only_helpers = [s for s in all_samples if s["is_helper"]]
    helper_priv_kb = sum(s["private_bytes_kb"] for s in only_helpers)
    helper_pws_kb = sum(s["private_working_set_kb"] for s in only_helpers)

    cpu_k = sum(s["cpu_kernel_ms"] for s in all_samples)
    cpu_u = sum(s["cpu_user_ms"] for s in all_samples)

    return {
        "timestamp_s": ts,
        "process_count": len(all_samples),
        "helper_process_count": len(only_helpers),
        "private_bytes_mb": round(priv_bytes_kb / 1024.0, 2),
        "commit_mb": round(commit_kb / 1024.0, 2),
        "private_working_set_mb": round(priv_ws_kb / 1024.0, 2),
        "total_working_set_raw_mb": round(raw_ws_kb / 1024.0, 2),
        "shared_pages_max_mb": round(shared_max_kb / 1024.0, 2),
        "dedup_working_set_mb": round(dedup_ws_kb / 1024.0, 2),
        "peak_working_set_mb": round(peak_ws_kb / 1024.0, 2),
        "helper_private_bytes_mb": round(helper_priv_kb / 1024.0, 2),
        "helper_private_ws_mb": round(helper_pws_kb / 1024.0, 2),
        "gpu_memory_mb": None,
        "cpu_total_ms": round(cpu_k + cpu_u, 2),
        "cpu_kernel_ms": round(cpu_k, 2),
        "cpu_user_ms": round(cpu_u, 2),
        "threads": sum(s["threads"] for s in all_samples),
        "handles": sum(s["handles"] for s in all_samples),
        "io_read_ops": sum(s["io_read_ops"] for s in all_samples),
        "io_write_ops": sum(s["io_write_ops"] for s in all_samples),
        "io_read_bytes": sum(s["io_read_bytes"] for s in all_samples),
        "io_write_bytes": sum(s["io_write_bytes"] for s in all_samples),
        "pids": [s["pid"] for s in all_samples],
    }


def compute_idle_cpu_pct(
    before: dict[str, Any], after: dict[str, Any], logical_cores: int | None = None
) -> dict[str, float]:
    dt_s = max(1e-6, after["timestamp_s"] - before["timestamp_s"])
    dcpu_ms = max(0.0, after["cpu_total_ms"] - before["cpu_total_ms"])
    cores = max(1, logical_cores or os.cpu_count() or 1)
    one_core_pct = (dcpu_ms / (dt_s * 1000.0)) * 100.0
    total_sys_pct = one_core_pct / cores
    return {
        "window_s": round(dt_s, 3),
        "delta_cpu_ms": round(dcpu_ms, 2),
        "idle_cpu_one_core_pct": round(one_core_pct, 3),
        "idle_cpu_system_pct": round(total_sys_pct, 3),
    }


def compute_percentiles(values: list[float]) -> dict[str, float | None]:
    clean = sorted(float(v) for v in values if v is not None)
    if not clean:
        return {"count": 0, "min": None, "p50": None, "p95": None, "p99": None, "max": None, "mean": None}

    def pct(p: float) -> float:
        if len(clean) == 1:
            return clean[0]
        k = (len(clean) - 1) * (p / 100.0)
        lo = math.floor(k)
        hi = math.ceil(k)
        if lo == hi:
            return clean[lo]
        return clean[lo] + (clean[hi] - clean[lo]) * (k - lo)

    return {
        "count": len(clean),
        "min": round(clean[0], 2),
        "p50": round(pct(50), 2),
        "p95": round(pct(95), 2),
        "p99": round(pct(99), 2),
        "max": round(clean[-1], 2),
        "mean": round(sum(clean) / len(clean), 2),
    }
