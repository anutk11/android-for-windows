package com.afw;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.KeyStoreSpi;
import java.security.NoSuchAlgorithmException;
import java.security.Provider;
import java.security.Security;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;

/**
 * Pure-Java "AndroidKeyStore" JCA Security Provider backed by a per-app persisted PKCS12 keystore
 * inside the app's private data directory. Allows banking and auth apps calling
 * KeyStore.getInstance("AndroidKeyStore") to store, load, and persist keys across launches.
 */
public final class AfwKeyStoreProvider extends Provider {
    public static final String PROVIDER_NAME = "AndroidKeyStore";
    private static final char[] STORE_PASS = "afw-keystore-v1".toCharArray();
    private static final Object sLock = new Object();
    private static volatile File sStoreFile;
    private static File sLoadedFile;
    private static KeyStore sSharedDelegate;
    private static volatile boolean sInstalled = false;

    public AfwKeyStoreProvider() {
        super(PROVIDER_NAME, 1.0, "AFW AndroidKeyStore Provider");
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
                }
            }
            if (!sInstalled && Security.getProvider(PROVIDER_NAME) == null) {
                Security.insertProviderAt(new AfwKeyStoreProvider(), 1);
                sInstalled = true;
            }
        }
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
            try {
                KeyStore ks = KeyStore.getInstance("PKCS12");
                if (f != null && f.isFile() && f.length() > 0) {
                    try (FileInputStream in = new FileInputStream(f)) {
                        ks.load(in, STORE_PASS);
                    } catch (Throwable ignored) {
                        ks.load(null, STORE_PASS);
                    }
                } else {
                    ks.load(null, STORE_PASS);
                }
                sSharedDelegate = ks;
                sLoadedFile = f;
            } catch (Throwable t) {
                throw new IllegalStateException("Failed to initialize AndroidKeyStore delegate", t);
            }
            return sSharedDelegate;
        }

        private static void persistLocked() {
            File f = sStoreFile;
            if (f == null || sSharedDelegate == null) return;
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            File tmp = new File(parent != null ? parent : new File("."), f.getName() + ".tmp");
            try {
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    sSharedDelegate.store(out, STORE_PASS);
                    out.flush();
                    try { out.getFD().sync(); } catch (Throwable ignored) {}
                }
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
            } catch (Throwable ignored) {
                tmp.delete();
            }
        }

        @Override
        public Key engineGetKey(String alias, char[] password) throws NoSuchAlgorithmException, UnrecoverableKeyException {
            synchronized (sLock) {
                try {
                    return ensureDelegateLocked().getKey(alias, password != null ? password : STORE_PASS);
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
                ensureDelegateLocked().setKeyEntry(alias, key, password != null ? password : STORE_PASS, chain);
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
                        ensureDelegateLocked().store(stream, password != null ? password : STORE_PASS);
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
                        ks.load(stream, password != null ? password : STORE_PASS);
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
