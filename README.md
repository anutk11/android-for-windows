# Android for Windows

הרצת אפליקציות אנדרואיד (`.apk`) על Windows **בלי אמולטור, בלי VM ובלי WSA** — תהליך Windows x64 טבעי שמטעין ומריץ ישירות את `libc.so`, `libc++_shared.so` ו-`libart.so` האמיתיים של Android 14, עם חלון Win32, גרפיקת OpenGL ES 2.0, אודיו WinMM + Media Foundation, רשת Winsock2, והרצת ספריות JNI טבעיות (`x86_64` ו-`arm64-v8a`).

Run real Android `.apk` apps natively on Windows x64 — **zero VM, zero emulator**. Runs real Android 14 Bionic `libc.so` and `libart.so` directly inside a native Windows process with Win32 GUI rendering, OpenGL ES 2.0 (`GLSurfaceView`), Winsock2 TCP/UDP/HTTP networking, Media Foundation & WIC media/image decoding, Win32 TrueType & Clipboard integration, and both `lib/x86_64/*.so` and in-process `lib/arm64-v8a/*.so` JNI execution.

## הפעלה מהירה ב-Windows (3 צעדים)

1. **הורדה:** הורידו את `android-for-windows-nightly.zip` מ-[Releases → nightly](../../releases/tag/nightly) (או את artifact `afw-windows` מ-GitHub Actions) וחלצו לתיקייה.
2. **התקנת סביבת הריצה (חד-פעמי):** הריצו את `setup_runtime.bat` (מוריד ומחלץ מקומית את קבצי Android 14 x86_64 Bionic + ART אל `runtime\`; נדרשת Python 3.9+).
3. **הרצת APK:**
   - לחצו פעמיים על `run_apk.bat` כדי להריץ את אפליקציית הדמו המובנית (`sample_music_app.apk` — סינתיסייזר מוזיקה, אוסצילוסקופ, תלת-ממד OpenGL ES 2.0, וספריות C++ JNI ב-`x86_64` וב-`arm64-v8a`).
   - או גררו כל קובץ `.apk` אל `run_apk.bat`, או הריצו מהטרמינל:
     ```bat
     afw-loader.exe --apk my_app.apk
     ```

### דגלים שימושיים ל-CLI
```bat
afw-loader.exe --apk app.apk [--width=420] [--height=740] [--headless] [--screenshot=screen.bmp] [--inject-click=X,Y] [--auto-exit=MS]
```

## ארכיטקטורה וסטטוס שערים

| שער / שכבה | מימוש ב-Windows | סטטוס |
|---|---|---|
| **M0 / ELF Loader** | `src/elf_loader.c` (RELA, RELR, APS2, IFUNC, RELRO, `dlopen`/`dlsym`) | ✅ עבר ב-CI |
| **G1 / Bionic `libc.so`** | `src/syscall.c`, `src/fd.c`, `src/vma.c`, `src/tls_patch.c` (`syscall`, `getdents64`, `fs:`) | ✅ עבר ב-CI |
| **G2 / Pthreads + C++ + Dynamic TLS** | `src/thread.c`, `src/tls_static.c`, `src/callback_bridge.c` (`clone`, `libc++_shared.so`, `thread_local`, DTV) | ✅ עבר ב-CI |
| **G3 / Real Android 14 `libart.so`** | `--art-gs` (אמולציית `%gs:` ל-ART), BoringSSL FIPS HMAC, `JNI_CreateJavaVM`, ריבוי חוטים + GC + JNI | ✅ עבר ב-CI |
| **G4/G5 / Win32 GUI, Audio, Media & Net** | `src/win_host.c` (Win32 HWND/DIB, WinMM `waveOut`, Media Foundation, WIC, GDI TrueType עברית/אנגלית, Clipboard), `src/net.c` (Winsock2 IPv4/IPv6 + `poll`/`epoll`/`pipe`/`eventfd`) | ✅ עבר ב-CI |
| **G6 / OpenGL ES 2.0 + ARM64 + AndroidX/GMS** | `src/gles_host.c` (`GLES20` / `GLSurfaceView`), `src/arm64_emu.c` (טוען ELF64 + מפרש ARMv8-A + גשר `JNIEnv` ל-`lib/arm64-v8a/*.so`), `framework/java/` (`AppCompat`, `Fragment`, `RecyclerView`, `LiveData`, `ViewModel`, `SQLite`, `Binder`/`Parcel`, `WebView`, `microG/GMS`) | ✅ עבר ב-CI |

## איך זה עובד מתחת למכסה המנוע

1. **טוען ELF ושכתוב בזמן טעינה (`src/elf_loader.c`, `src/patch.c`, `src/tls_patch.c`):** טוען קבצי ELF x86_64 של אנדרואיד לזיכרון Windows, מנתח זרימת בקרה (CFG), משכתב הוראות `syscall`, `%fs:` ו-`%gs:` (ב-`libart.so`) ל-trampolines בטוחים, ומעדכן חתימת FIPS של BoringSSL `libcrypto.so`.
2. **שכבת Linux Syscall, Threads & Networking (`src/syscall.c`, `src/vma.c`, `src/fd.c`, `src/thread.c`, `src/net.c`):** ממפה `mmap`/`mprotect`/`madvise`, מערכת קבצים וירטואלית (`/proc/self/maps`, `/etc/hosts`, `/dev/null`), `getdents64`, `futex` (כולל `FUTEX_REQUEUE`), `clone(56)` ו-sockets (`Winsock2` + `poll`/`epoll`/`pipe`/`eventfd`) מעל Win32.
3. **ART + OpenGL ES 2.0 + ARM64 + Android SDK (`test/afw_apk_launcher.cpp`, `src/win_host.c`, `src/gles_host.c`, `src/arm64_emu.c`, `framework/java/`):** מאתחל את `libart.so` האמיתי של Android 14, מפענח `AndroidManifest.xml` (AXML בינארי) ו-`resources.arsc`, מחלץ ספריות `lib/x86_64/*.so` ו-`lib/arm64-v8a/*.so`, מריץ את מחזור החיים של Android/AndroidX, מרנדר `View`/`Canvas`/`GLSurfaceView`, ומחבר אודיו, מדיה, תמונות, גופנים, רשת ולוח גזירה ישירות ל-Windows.

## בנייה מקומית

נדרשים `clang-cl` ו-Windows SDK (הבנייה והבדיקות רצות אוטומטית בכל push ב-GitHub Actions):
```bat
build.bat
```
