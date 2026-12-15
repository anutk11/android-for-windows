import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import androidx.core.content.ContextCompat;
import com.afw.AfwKeyStoreProvider;
import com.afw.AfwPermissionManager;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/**
 * Automated V2 Phase 8 Security & Isolation tests (Java framework side):
 *   1. AfwPermissionManager: explicit deny/grant, strict default-deny on dangerous
 *      permissions, normal permissions allowed, persistence & disk reload, wired
 *      through Context, PackageManager, and ContextCompat.
 *   2. AfwKeyStoreProvider: per-app 256-bit random master key (no hardcoded password),
 *      DPAPI master key override, persistence across reloads, and one-way migration
 *      from legacy "afw-keystore-v1" PKCS12 keystore.
 */
public final class AfwSecurityTest {
    private static int sPass = 0, sFail = 0;

    private static void check(String what, boolean ok) {
        if (ok) sPass++;
        else {
            sFail++;
            System.err.println("FAIL: " + what);
        }
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteTree(c);
        }
        f.delete();
    }

    private static void testPermissionPolicy() throws Exception {
        File tmpDir = Files.createTempDirectory("afw_perm_test_").toFile();
        try {
            File policyFile = new File(tmpDir, "permissions.json");
            AfwPermissionManager.configureForTesting(policyFile, true /* strict default-deny */);

            Context ctx = new ContextWrapper(null) {
                @Override public File getFilesDir() { return new File(tmpDir, "files"); }
                @Override public File getDataDir() { return tmpDir; }
            };
            PackageManager pm = new PackageManager();

            // Strict mode: dangerous permissions default to DENIED, normal permissions GRANTED
            check("strict mode denies dangerous CAMERA by default",
                ctx.checkSelfPermission("android.permission.CAMERA") == PackageManager.PERMISSION_DENIED
                && ContextCompat.checkSelfPermission(ctx, "android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_DENIED
                && pm.checkPermission("android.permission.ACCESS_FINE_LOCATION", "com.test") == PackageManager.PERMISSION_DENIED);
            check("strict mode allows normal INTERNET permission",
                ctx.checkSelfPermission("android.permission.INTERNET") == PackageManager.PERMISSION_GRANTED);
            check("null/empty permission always denied",
                ctx.checkSelfPermission(null) == PackageManager.PERMISSION_DENIED
                && ctx.checkSelfPermission("") == PackageManager.PERMISSION_DENIED);

            // Grant CAMERA, explicitly revoke INTERNET -> both persisted to permissions.json
            AfwPermissionManager.grantPermission("android.permission.CAMERA");
            AfwPermissionManager.revokePermission("android.permission.INTERNET");
            check("explicit grant & revoke take immediate effect",
                ctx.checkSelfPermission("android.permission.CAMERA") == PackageManager.PERMISSION_GRANTED
                && ctx.checkSelfPermission("android.permission.INTERNET") == PackageManager.PERMISSION_DENIED
                && policyFile.isFile());

            // Simulate fresh app launch loading permissions.json from disk
            AfwPermissionManager.configureForTesting(policyFile, false);
            check("permissions.json reloads strict flag, grants, and revocations across restarts",
                ctx.checkSelfPermission("android.permission.CAMERA") == PackageManager.PERMISSION_GRANTED
                && ctx.checkSelfPermission("android.permission.INTERNET") == PackageManager.PERMISSION_DENIED
                && ctx.checkSelfPermission("android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_DENIED);
        } finally {
            AfwPermissionManager.resetForTesting();
            deleteTree(tmpDir);
        }
    }

    private static void testKeystorePerAppMasterKeyAndLegacyMigration() throws Exception {
        File tmpDir = Files.createTempDirectory("afw_ks_test_").toFile();
        try {
            // 1. Fresh app dir generates random 256-bit per-app key file (never hardcoded password)
            AfwKeyStoreProvider.setMasterKeyOverride(null);
            AfwKeyStoreProvider.install(tmpDir);
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);

            KeyGenerator kg = KeyGenerator.getInstance("AES");
            kg.init(256);
            SecretKey sk = kg.generateKey();
            ks.setEntry("afw_token_key", new KeyStore.SecretKeyEntry(sk), null);

            File p12 = new File(tmpDir, "afw_keystore.p12");
            File keyFile = new File(tmpDir, "afw_keystore.key");
            check("per-app random master key file created and not hardcoded",
                p12.isFile() && keyFile.isFile()
                && "per-app-random-file".equals(AfwKeyStoreProvider.getActiveKeySource()));

            // Verify raw PKCS12 CANNOT be opened with the old hardcoded password!
            boolean openedWithOldHardcoded = false;
            try (java.io.FileInputStream fis = new java.io.FileInputStream(p12)) {
                KeyStore raw = KeyStore.getInstance("PKCS12");
                raw.load(fis, "afw-keystore-v1".toCharArray());
                openedWithOldHardcoded = true;
            } catch (Throwable expected) {
                openedWithOldHardcoded = false;
            }
            check("new keystore rejects old hardcoded password 'afw-keystore-v1'", !openedWithOldHardcoded);

            // Verify reload with persisted random key recovers exact AES secret bytes
            AfwKeyStoreProvider.install(new File(tmpDir, "other_reset"));
            AfwKeyStoreProvider.install(tmpDir);
            KeyStore ks2 = KeyStore.getInstance("AndroidKeyStore");
            ks2.load(null);
            SecretKey loaded = (SecretKey) ks2.getKey("afw_token_key", null);
            check("key survives restart under per-app random master key",
                loaded != null && java.util.Arrays.equals(sk.getEncoded(), loaded.getEncoded()));

            // 2. Legacy keystore automatic one-way migration -> re-encrypted under DPAPI override key
            File legacyDir = new File(tmpDir, "legacy_app");
            legacyDir.mkdirs();
            File legacyP12 = new File(legacyDir, "afw_keystore.p12");
            KeyStore oldKs = KeyStore.getInstance("PKCS12");
            oldKs.load(null, "afw-keystore-v1".toCharArray());
            oldKs.setKeyEntry("legacy_alias", sk, "afw-keystore-v1".toCharArray(), null);
            try (FileOutputStream fos = new FileOutputStream(legacyP12)) {
                oldKs.store(fos, "afw-keystore-v1".toCharArray());
            }

            AfwKeyStoreProvider.install(legacyDir);
            AfwKeyStoreProvider.setMasterKeyOverride("DPAPI-Unwrapped-256bit-Master-Secret-XYZ".toCharArray());
            KeyStore migratedKs = KeyStore.getInstance("AndroidKeyStore");
            migratedKs.load(null);
            SecretKey migratedKey = (SecretKey) migratedKs.getKey("legacy_alias", null);
            boolean legacyStillOpensWithHardcoded = false;
            try (java.io.FileInputStream fis = new java.io.FileInputStream(legacyP12)) {
                KeyStore raw = KeyStore.getInstance("PKCS12");
                raw.load(fis, "afw-keystore-v1".toCharArray());
                legacyStillOpensWithHardcoded = true;
            } catch (Throwable expected) {
                legacyStillOpensWithHardcoded = false;
            }
            check("legacy keystore auto-migrates and re-encrypts under DPAPI master key",
                migratedKey != null
                && java.util.Arrays.equals(sk.getEncoded(), migratedKey.getEncoded())
                && !legacyStillOpensWithHardcoded
                && "dpapi-override".equals(AfwKeyStoreProvider.getActiveKeySource()));
        } finally {
            AfwKeyStoreProvider.setMasterKeyOverride(null);
            deleteTree(tmpDir);
        }
    }

    private static void testBiometricHonesty() {
        android.hardware.biometrics.BiometricManager bm = new android.hardware.biometrics.BiometricManager();
        try {
            // Default without real Windows Hello: MUST honestly report NO_HARDWARE (never spoof)
            android.hardware.biometrics.BiometricManager.setHostWindowsHelloAvailableForTesting(Boolean.FALSE);
            check("biometric STRONG reports NO_HARDWARE without Windows Hello",
                bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    == android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE);
            check("biometric WEAK reports NO_HARDWARE without Windows Hello",
                bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK)
                    == android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE);
            check("biometric DEVICE_CREDENTIAL reports NO_HARDWARE without Windows Hello",
                bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    == android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE);

            // When host confirms Windows Hello is available: WEAK & DEVICE_CREDENTIAL succeed, STRONG-only stays NO_HARDWARE
            android.hardware.biometrics.BiometricManager.setHostWindowsHelloAvailableForTesting(Boolean.TRUE);
            check("biometric WEAK & DEVICE_CREDENTIAL succeed when Windows Hello available, STRONG-only stays NO_HARDWARE",
                bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
                && bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK)
                    == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
                && bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    == android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE);
        } finally {
            android.hardware.biometrics.BiometricManager.setHostWindowsHelloAvailableForTesting(null);
        }
    }

    public static void main(String[] args) throws Exception {
        testPermissionPolicy();
        testKeystorePerAppMasterKeyAndLegacyMigration();
        testBiometricHonesty();
        System.out.println("AfwSecurityTest: " + sPass + " passed, " + sFail + " failed");
        if (sFail != 0) System.exit(1);
    }
}
