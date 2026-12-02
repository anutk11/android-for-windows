# Android for Windows

הרצת אפליקציות אנדרואיד (`.apk`) על Windows **בלי אמולטור, בלי VM ובלי WSA** — תהליך Windows x64 טבעי שמטעין ומריץ ישירות את `libc.so`, `libc++_shared.so` ו-`libart.so` האמיתיים של Android 14, עם חלון Win32, גרפיקת OpenGL ES 2.0, אודיו WinMM + Media Foundation, רשת Winsock2, והרצת ספריות JNI טבעיות (`x86_64` ו-`arm64-v8a`).

Run real Android `.apk` apps natively on Windows x64 — **zero VM, zero emulator**. Runs real Android 14 Bionic `libc.so` and `libart.so` directly inside a native Windows process with Win32 GUI rendering, OpenGL ES 2.0 (`GLSurfaceView`), Winsock2 TCP/UDP/HTTP networking, Media Foundation & WIC media/image decoding, Win32 TrueType & Clipboard integration, and both `lib/x86_64/*.so` and in-process `lib/arm64-v8a/*.so` JNI execution.

## התקנה והפעלה מהירה ב-Windows

1. **הורדה:** הורידו את `android-for-windows-nightly.zip` מ-[Releases → nightly](../../releases/tag/nightly) (או את artifact `afw-windows` מ-GitHub Actions) וחלצו לתיקייה.
2. **התקנה בלחיצה אחת (ללא הרשאות מנהל):** הריצו את `install_afw.bat`:
   - מתקין אל `%LOCALAPPDATA%\AndroidForWindows`
   - מוריד חד-פעמי את סביבת הריצה של Android 14 (`setup_runtime.bat`, נדרשת Python 3.9+)
   - משייך קבצי `.apk`, `.apks` ו-`.xapk` לפתיחה בדאבל-קליק
   - יוצר קיצורי דרך בשולחן העבודה ובתפריט Start ל-**Android for Windows** (`afw_manager.py`)
3. **מנהל האפליקציות וחנות האפליקציות (`afw_manager.py`):**
   - **Installed Apps:** התקנה/הרצה/הסרה של כל קובץ `.apk` / `.apks` / `.xapk` מקומי.
   - **App Store:** התקנה בלחיצה של **Aurora Store** (לקוח קוד פתוח ל-Google Play), **F-Droid**, אפליקציות ניווט קוד פתוח (**OsmAnd~**, **Organic Maps**), ונגנים/כלים מאומתים.
   - **Hardware & Settings:** בחירת רזולוציה (Phone / Tablet / Desktop), הגדרת קואורדינטות GPS חיות (`gps.txt`), והסרה נקייה דרך `uninstall_afw.bat`.

### דגלים שימושיים ל-CLI
```bat
afw-loader.exe --apk app.apk [--width=420] [--height=740] [--headless] [--screenshot=screen.bmp] [--inject-click=X,Y] [--auto-exit=MS]
```

## תמיכת חומרה ומערכת ב-Windows

- **תצוגה ומסך מגע:** חלון Win32 UTF-16, רנדור DIB 60 FPS, מגע רב-נקודתי (`WM_POINTER`), עכבר + גלגלת (`WM_MOUSEWHEEL`), קליק ימני = כפתור Back.
- **מקלדת מלאה:** מיפוי מלא של מקלדת פיזית (אותיות, ספרות, Numpad, F1–F12, חצים, מקשי מדיה/ווליום) + קלט Unicode/עברית מלא (`WM_CHAR` + GDI TrueType).
- **אודיו ומיקרופון:** השמעת PCM (`WinMM waveOut`), פענוח MP3/AAC/FLAC/OGG/MP4 (`Media Foundation`), והקלטת מיקרופון (`WinMM waveIn` → `AudioRecord` / `MediaRecorder`).
- **קבצים, קישורים, GPS וחיישנים:** בוחר קבצים מובנה של Windows (`GetOpenFileNameW` עבור `ACTION_OPEN_DOCUMENT`), פתיחת קישורי `http/https` בדפדפן Windows (`ShellExecuteW`), ספק מיקום `LocationManager` + `FusedLocationProviderClient` (`AFW_GPS` / `gps.txt`), חיישנים (`SensorManager`), ושירותי מערכת (`PowerManager`, `Vibrator`, `WifiManager`, `TelephonyManager`, `AlarmManager`, `InputMethodManager`).
- **גרפיקה ו-NDK:** מנוע `OpenGL ES 2.0` (`src/gles_host.c`) + shims ישירים ל-`libEGL.so`, `libGLESv2.so`, `libandroid.so` ו-`liblog.so`, וכן מפרש ARM64 מובנה (`src/arm64_emu.c`) לספריות `lib/arm64-v8a/*.so`.

## ארכיטקטורה וסטטוס שערים

| שער / שכבה | מימוש ב-Windows | סטטוס |
|---|---|---|
| **M0 / ELF Loader** | `src/elf_loader.c` (RELA, RELR, APS2, IFUNC, RELRO, `dlopen`/`dlsym`) | ✅ עבר ב-CI |
| **G1 / Bionic `libc.so`** | `src/syscall.c`, `src/fd.c`, `src/vma.c`, `src/tls_patch.c` (`syscall`, `getdents64`, `fs:`) | ✅ עבר ב-CI |
| **G2 / Pthreads + C++ + Dynamic TLS** | `src/thread.c`, `src/tls_static.c`, `src/callback_bridge.c` (`clone`, `libc++_shared.so`, `thread_local`, DTV) | ✅ עבר ב-CI |
| **G3 / Real Android 14 `libart.so`** | `--art-gs` (אמולציית `%gs:` ל-ART), BoringSSL FIPS HMAC, `JNI_CreateJavaVM`, ריבוי חוטים + GC + JNI | ✅ עבר ב-CI |
| **G4/G5 / Win32 GUI, Audio, Mic, Touch, Net** | `src/win_host.c` (Win32 UTF-16 HWND/DIB, `WM_POINTER`, `WM_MOUSEWHEEL`, `waveOut`/`waveIn`, Media Foundation, WIC, TrueType עברית, File Picker, GPS, `ShellExecuteW`), `src/net.c` (Winsock2 IPv4/IPv6 + `poll`/`epoll`/`pipe`/`eventfd`) | ✅ עבר ב-CI |
| **G6 / OpenGL ES 2.0 + NDK + ARM64 + AndroidX/microG** | `src/gles_host.c`, `src/bionic_shim.c` (`libEGL`/`libGLESv2`/`libandroid`/`liblog`), `src/arm64_emu.c`, `framework/java/` (`AppCompat`, `ConstraintLayout`, `RecyclerView`, `VectorDrawable`, `SQLite`, `WebView`, `microG/GMS Location/Maps/SignIn/Firebase`) | ✅ עבר ב-CI |

> **הערת תאימות כנה:** אפליקציות אנדרואיד רבות (כולל אפליקציות Material 3 מאומתות מ-F-Droid כגון OpenCalculator, Vanilla Music, Fossify Music/FileManager/Clock, Markor ו-2048) מותקנות ורצות ישירות על Windows ללא VM. אפליקציות שדורשות אימות **Google Play Integrity / SafetyNet** קנייני, **DRM (Widevine)**, ספריות נייטיב שחורגות ממדיניות האבטחה, או מנוע Chromium/NDK מרובה-ספריות כבד (כגון Waze או משחקי Unity כבדים) עשויות להידרש להתאמות נוספות או שלא לפעול במלואן.

## בנייה מקומית

נדרשים `clang-cl` ו-Windows SDK (הבנייה והבדיקות רצות אוטומטית בכל push ב-GitHub Actions):
```bat
build.bat
```
