package com.afw;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.KeyStoreSpi;
import java.security.NoSuchAlgorithmException;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Security;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;

/**
 * Pure-Java "AndroidKeyStore" JCA Security Provider backed by a per-app persisted PKCS12 keystore
 * inside the app's private data directory.
 *
 * V2 Phase 8 Security:
 *   - Eliminates the hardcoded keystore password.
 *   - Uses a per-app 256-bit random master key supplied either from Windows DPAPI
 *     (unwrapped by afw_manager.py into AFW_KEYSTORE_MASTER_KEY) or generated via
 *     SecureRandom and stored with owner-only permissions in <appDataDir>/afw_keystore.key.
 *   - Automatically migrates legacy pre-Phase-8 keystores on first load and re-encrypts
 *     them under the per-app random master key.
 */
public final class AfwKeyStoreProvider extends Provider {
    public static final String PROVIDER_NAME = "AndroidKeyStore";
    private static final char[] LEGACY_MIGRATION_PASS = "afw-keystore-v1".toCharArray();
    private static final String ENV_MASTER_KEY = "AFW_KEYSTORE_MASTER_KEY";
    private static final String KEY_FILE_NAME = "afw_keystore.key";

    private static final Object sLock = new Object();
    private static volatile File sStoreFile;
    private static File sLoadedFile;
    private static KeyStore sSharedDelegate;
    private static char[] sMasterPass;
    private static String sKeySource = "uninitialized";
    private static volatile boolean sInstalled = false;

    public AfwKeyStoreProvider() {
        super(PROVIDER_NAME, 2.0, "AFW AndroidKeyStore Provider (DPAPI / Per-App Random Master Key)");
        put("KeyStore." + PROVIDER_NAME, AfwKeyStoreSpi.class.getName());
    }

    public static void install(File appDataDir) {
        synchronized (sLock) {
            if (appDataDir != null) {
                File next = new File(appDataDir, "afw_keystore.p12");
                if (sStoreFile == null || !sStoreFile.equals(next)) {
                    sStoreFile = next;
                    sSharedDelegate = null;
                    sLoadedFile = null;
                    clearMasterPassLocked();
                }
            }
            if (!sInstalled && Security.getProvider(PROVIDER_NAME) == null) {
                Security.insertProviderAt(new AfwKeyStoreProvider(), 1);
                sInstalled = true;
            }
        }
    }

    /** Test/host hook to set an explicit master key (e.g., unwrapped from DPAPI). */
    public static void setMasterKeyOverride(char[] keyChars) {
        synchronized (sLock) {
            clearMasterPassLocked();
            sSharedDelegate = null;
            sLoadedFile = null;
            if (keyChars != null && keyChars.length >= 16) {
                sMasterPass = keyChars.clone();
                sKeySource = "dpapi-override";
            } else {
                sKeySource = "uninitialized";
            }
        }
    }

    public static String getActiveKeySource() {
        synchronized (sLock) {
            return sKeySource;
        }
    }

    private static void clearMasterPassLocked() {
        if (sMasterPass != null) {
            Arrays.fill(sMasterPass, '\0');
            sMasterPass = null;
        }
        sKeySource = "uninitialized";
    }

    private static String generateRandomMasterKey() {
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }

    private static void restrictFilePermissions(File f) {
        try {
            f.setReadable(false, false);
            f.setWritable(false, false);
            f.setExecutable(false, false);
            f.setReadable(true, true);
            f.setWritable(true, true);
        } catch (Throwable ignored) {}
    }

    private static char[] resolveMasterPassLocked() {
        if (sMasterPass != null && sMasterPass.length >= 16) {
            return sMasterPass;
        }
        String envKey = System.getenv(ENV_MASTER_KEY);
        if (envKey != null && envKey.trim().length() >= 16) {
            sMasterPass = envKey.trim().toCharArray();
            sKeySource = "dpapi-env";
            return sMasterPass;
        }
        File store = sStoreFile;
        if (store != null) {
            File dir = store.getParentFile();
            if (dir != null && !dir.exists()) dir.mkdirs();
            File keyFile = new File(dir != null ? dir : new File("."), KEY_FILE_NAME);
            if (keyFile.isFile() && keyFile.length() >= 16 && keyFile.length() <= 512) {
                try (FileInputStream in = new FileInputStream(keyFile)) {
                    byte[] buf = new byte[(int) keyFile.length()];
                    int off = 0;
                    while (off < buf.length) {
                        int r = in.read(buf, off, buf.length - off);
                        if (r <= 0) break;
                        off += r;
                    }
                    String s = new String(buf, 0, off, StandardCharsets.UTF_8).trim();
                    Arrays.fill(buf, (byte) 0);
                    if (s.length() >= 16) {
                        sMasterPass = s.toCharArray();
                        sKeySource = "per-app-random-file";
                        return sMasterPass;
                    }
                } catch (Throwable ignored) {}
            }
            String generated = generateRandomMasterKey();
            File tmp = new File(dir != null ? dir : new File("."), KEY_FILE_NAME + ".tmp");
            try {
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    restrictFilePermissions(tmp);
                    out.write(generated.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    try { out.getFD().sync(); } catch (Throwable ignored) {}
                }
                restrictFilePermissions(tmp);
                try {
                    java.nio.file.Files.move(tmp.toPath(), keyFile.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (Throwable ignored) {
                    if (!tmp.renameTo(keyFile)) tmp.delete();
                }
                restrictFilePermissions(keyFile);
                sMasterPass = generated.toCharArray();
                sKeySource = "per-app-random-file";
                return sMasterPass;
            } catch (Throwable ignored) {
                tmp.delete();
            }
        }
        sMasterPass = generateRandomMasterKey().toCharArray();
        sKeySource = "ephemeral-random";
        return sMasterPass;
    }

    static File getStoreFile() {
        return sStoreFile;
    }

    public static final class AfwKeyStoreSpi extends KeyStoreSpi {
        private static KeyStore ensureDelegateLocked() {
            File f = sStoreFile;
            if (sSharedDelegate != null && ((f == null && sLoadedFile == null) || (f != null && f.equals(sLoadedFile)))) {
                return sSharedDelegate;
            }
            char[] pass = resolveMasterPassLocked();
            try {
                KeyStore ks = KeyStore.getInstance("PKCS12");
                boolean migratedLegacy = false;
                if (f != null && f.isFile() && f.length() > 0) {
                    boolean loaded = false;
                    try (FileInputStream in = new FileInputStream(f)) {
                        ks.load(in, pass);
                        loaded = true;
                    } catch (Throwable primaryFailed) {
                        // One-way automatic migration from pre-Phase-8 legacy keystore password
                        try (FileInputStream in2 = new FileInputStream(f)) {
                            KeyStore legacyKs = KeyStore.getInstance("PKCS12");
                            legacyKs.load(in2, LEGACY_MIGRATION_PASS);
                            KeyStore freshKs = KeyStore.getInstance("PKCS12");
                            freshKs.load(null, pass);
                            Enumeration<String> aliases = legacyKs.aliases();
                            while (aliases.hasMoreElements()) {
                                String alias = aliases.nextElement();
                                if (legacyKs.isKeyEntry(alias)) {
                                    Key k = legacyKs.getKey(alias, LEGACY_MIGRATION_PASS);
                                    Certificate[] chain = legacyKs.getCertificateChain(alias);
                                    freshKs.setKeyEntry(alias, k, pass, chain);
                                } else if (legacyKs.isCertificateEntry(alias)) {
                                    freshKs.setCertificateEntry(alias, legacyKs.getCertificate(alias));
                                }
                            }
                            ks = freshKs;
                            loaded = true;
                            migratedLegacy = true;
                        } catch (Throwable ignored) {}
                    }
                    if (!loaded) {
                        ks.load(null, pass);
                    }
                } else {
                    ks.load(null, pass);
                }
                sSharedDelegate = ks;
                sLoadedFile = f;
                if (migratedLegacy) {
                    persistLocked();
                }
            } catch (Throwable t) {
                throw new IllegalStateException("Failed to initialize AndroidKeyStore delegate", t);
            }
            return sSharedDelegate;
        }

        private static void persistLocked() {
            File f = sStoreFile;
            if (f == null || sSharedDelegate == null) return;
            char[] pass = resolveMasterPassLocked();
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            File tmp = new File(parent != null ? parent : new File("."), f.getName() + ".tmp");
            try {
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    restrictFilePermissions(tmp);
                    sSharedDelegate.store(out, pass);
                    out.flush();
                    try { out.getFD().sync(); } catch (Throwable ignored) {}
                }
                restrictFilePermissions(tmp);
                try {
                    java.nio.file.Files.move(tmp.toPath(), f.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (Throwable atomicFallback) {
                    try {
                        java.nio.file.Files.move(tmp.toPath(), f.toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } catch (Throwable renameFallback) {
                        if (!tmp.renameTo(f)) {
                            tmp.delete();
                        }
                    }
                }
                restrictFilePermissions(f);
            } catch (Throwable ignored) {
                tmp.delete();
            }
        }

        @Override
        public Key engineGetKey(String alias, char[] password) throws NoSuchAlgorithmException, UnrecoverableKeyException {
            synchronized (sLock) {
                try {
                    return ensureDelegateLocked().getKey(alias, password != null ? password : resolveMasterPassLocked());
                } catch (KeyStoreException e) {
                    return null;
                }
            }
        }

        @Override
        public Certificate[] engineGetCertificateChain(String alias) {
            synchronized (sLock) {
                try {
                    return ensureDelegateLocked().getCertificateChain(alias);
                } catch (KeyStoreException e) {
                    return null;
                }
            }
        }

        @Override
        public Certificate engineGetCertificate(String alias) {
            synchronized (sLock) {
                try {
                    return ensureDelegateLocked().getCertificate(alias);
                } catch (KeyStoreException e) {
                    return null;
                }
            }
        }

        @Override
        public Date engineGetCreationDate(String alias) {
            synchronized (sLock) {
                try {
                    return ensureDelegateLocked().getCreationDate(alias);
                } catch (KeyStoreException e) {
                    return null;
                }
            }
        }

        @Override
        public void engineSetKeyEntry(String alias, Key key, char[] password, Certificate[] chain) throws KeyStoreException {
            synchronized (sLock) {
                ensureDelegateLocked().setKeyEntry(alias, key, password != null ? password : resolveMasterPassLocked(), chain);
                persistLocked();
            }
        }

        @Override
        public void engineSetKeyEntry(String alias, byte[] key, Certificate[] chain) throws KeyStoreException {
            synchronized (sLock) {
                ensureDelegateLocked().setKeyEntry(alias, key, chain);
                persistLocked();
            }
        }

        @Override
        public void engineSetCertificateEntry(String alias, Certificate cert) throws KeyStoreException {
            synchronized (sLock) {
                ensureDelegateLocked().setCertificateEntry(alias, cert);
                persistLocked();
            }
        }

        @Override
        public void engineSetEntry(String alias, KeyStore.Entry entry, KeyStore.ProtectionParameter protParam)
                throws KeyStoreException {
            synchronized (sLock) {
                KeyStore.ProtectionParameter effective = protParam;
                if (!(entry instanceof KeyStore.TrustedCertificateEntry)) {
                    if (!(protParam instanceof KeyStore.PasswordProtection)) {
                        effective = new KeyStore.PasswordProtection(resolveMasterPassLocked());
                    }
                } else {
                    effective = null;
                }
                ensureDelegateLocked().setEntry(alias, entry, effective);
                persistLocked();
            }
        }

        @Override
        public KeyStore.Entry engineGetEntry(String alias, KeyStore.ProtectionParameter protParam)
                throws KeyStoreException, NoSuchAlgorithmException, java.security.UnrecoverableEntryException {
            synchronized (sLock) {
                KeyStore delegate = ensureDelegateLocked();
                if (!delegate.containsAlias(alias)) {
                    return null;
                }
                KeyStore.ProtectionParameter effective = protParam;
                if (delegate.isCertificateEntry(alias)) {
                    effective = null;
                } else if (!(protParam instanceof KeyStore.PasswordProtection)) {
                    effective = new KeyStore.PasswordProtection(resolveMasterPassLocked());
                }
                return delegate.getEntry(alias, effective);
            }
        }

        @Override
        public void engineDeleteEntry(String alias) throws KeyStoreException {
            synchronized (sLock) {
                ensureDelegateLocked().deleteEntry(alias);
                persistLocked();
            }
        }

        @Override
        public Enumeration<String> engineAliases() {
            synchronized (sLock) {
                try {
                    return Collections.enumeration(Collections.list(ensureDelegateLocked().aliases()));
                } catch (KeyStoreException e) {
                    return Collections.emptyEnumeration();
                }
            }
        }

        @Override
        public boolean engineContainsAlias(String alias) {
            synchronized (sLock) {
                try {
                    return alias != null && ensureDelegateLocked().containsAlias(alias);
                } catch (KeyStoreException e) {
                    return false;
                }
            }
        }

        @Override
        public int engineSize() {
            synchronized (sLock) {
                try {
                    return ensureDelegateLocked().size();
                } catch (KeyStoreException e) {
                    return 0;
                }
            }
        }

        @Override
        public boolean engineIsKeyEntry(String alias) {
            synchronized (sLock) {
                try {
                    return alias != null && ensureDelegateLocked().isKeyEntry(alias);
                } catch (KeyStoreException e) {
                    return false;
                }
            }
        }

        @Override
        public boolean engineIsCertificateEntry(String alias) {
            synchronized (sLock) {
                try {
                    return alias != null && ensureDelegateLocked().isCertificateEntry(alias);
                } catch (KeyStoreException e) {
                    return false;
                }
            }
        }

        @Override
        public String engineGetCertificateAlias(Certificate cert) {
            synchronized (sLock) {
                try {
                    return ensureDelegateLocked().getCertificateAlias(cert);
                } catch (KeyStoreException e) {
                    return null;
                }
            }
        }

        @Override
        public void engineStore(OutputStream stream, char[] password)
                throws IOException, NoSuchAlgorithmException, CertificateException {
            synchronized (sLock) {
                try {
                    if (stream != null) {
                        ensureDelegateLocked().store(stream, password != null ? password : resolveMasterPassLocked());
                    } else {
                        persistLocked();
                    }
                } catch (KeyStoreException e) {
                    throw new IOException(e);
                }
            }
        }

        @Override
        public void engineLoad(InputStream stream, char[] password)
                throws IOException, NoSuchAlgorithmException, CertificateException {
            synchronized (sLock) {
                if (stream != null) {
                    try {
                        KeyStore ks = KeyStore.getInstance("PKCS12");
                        ks.load(stream, password != null ? password : resolveMasterPassLocked());
                        sSharedDelegate = ks;
                        sLoadedFile = sStoreFile;
                    } catch (KeyStoreException e) {
                        throw new IOException(e);
                    }
                } else {
                    ensureDelegateLocked();
                }
            }
        }
    }
}
