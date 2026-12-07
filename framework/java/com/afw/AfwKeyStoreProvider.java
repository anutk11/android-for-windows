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
    private static volatile File sStoreFile;
    private static volatile boolean sInstalled = false;

    public AfwKeyStoreProvider() {
        super(PROVIDER_NAME, 1.0, "AFW AndroidKeyStore Provider");
        put("KeyStore." + PROVIDER_NAME, AfwKeyStoreSpi.class.getName());
    }

    public static synchronized void install(File appDataDir) {
        if (appDataDir != null) {
            sStoreFile = new File(appDataDir, "afw_keystore.p12");
        }
        if (!sInstalled && Security.getProvider(PROVIDER_NAME) == null) {
            Security.insertProviderAt(new AfwKeyStoreProvider(), 1);
            sInstalled = true;
        }
    }

    static File getStoreFile() {
        return sStoreFile;
    }

    public static final class AfwKeyStoreSpi extends KeyStoreSpi {
        private KeyStore mDelegate;

        private synchronized KeyStore ensureDelegate() {
            if (mDelegate != null) return mDelegate;
            try {
                KeyStore ks = KeyStore.getInstance("PKCS12");
                File f = getStoreFile();
                if (f != null && f.isFile() && f.length() > 0) {
                    try (FileInputStream in = new FileInputStream(f)) {
                        ks.load(in, STORE_PASS);
                    } catch (Throwable ignored) {
                        ks.load(null, STORE_PASS);
                    }
                } else {
                    ks.load(null, STORE_PASS);
                }
                mDelegate = ks;
            } catch (Throwable t) {
                throw new IllegalStateException("Failed to initialize AndroidKeyStore delegate", t);
            }
            return mDelegate;
        }

        private synchronized void persist() {
            File f = getStoreFile();
            if (f == null || mDelegate == null) return;
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (FileOutputStream out = new FileOutputStream(f)) {
                mDelegate.store(out, STORE_PASS);
            } catch (Throwable ignored) {}
        }

        @Override
        public Key engineGetKey(String alias, char[] password) throws NoSuchAlgorithmException, UnrecoverableKeyException {
            try {
                return ensureDelegate().getKey(alias, password != null ? password : STORE_PASS);
            } catch (KeyStoreException e) {
                return null;
            }
        }

        @Override
        public Certificate[] engineGetCertificateChain(String alias) {
            try {
                return ensureDelegate().getCertificateChain(alias);
            } catch (KeyStoreException e) {
                return null;
            }
        }

        @Override
        public Certificate engineGetCertificate(String alias) {
            try {
                return ensureDelegate().getCertificate(alias);
            } catch (KeyStoreException e) {
                return null;
            }
        }

        @Override
        public Date engineGetCreationDate(String alias) {
            try {
                return ensureDelegate().getCreationDate(alias);
            } catch (KeyStoreException e) {
                return null;
            }
        }

        @Override
        public void engineSetKeyEntry(String alias, Key key, char[] password, Certificate[] chain) throws KeyStoreException {
            ensureDelegate().setKeyEntry(alias, key, password != null ? password : STORE_PASS, chain);
            persist();
        }

        @Override
        public void engineSetKeyEntry(String alias, byte[] key, Certificate[] chain) throws KeyStoreException {
            ensureDelegate().setKeyEntry(alias, key, chain);
            persist();
        }

        @Override
        public void engineSetCertificateEntry(String alias, Certificate cert) throws KeyStoreException {
            ensureDelegate().setCertificateEntry(alias, cert);
            persist();
        }

        @Override
        public void engineDeleteEntry(String alias) throws KeyStoreException {
            ensureDelegate().deleteEntry(alias);
            persist();
        }

        @Override
        public Enumeration<String> engineAliases() {
            try {
                return ensureDelegate().aliases();
            } catch (KeyStoreException e) {
                return Collections.emptyEnumeration();
            }
        }

        @Override
        public boolean engineContainsAlias(String alias) {
            try {
                return alias != null && ensureDelegate().containsAlias(alias);
            } catch (KeyStoreException e) {
                return false;
            }
        }

        @Override
        public int engineSize() {
            try {
                return ensureDelegate().size();
            } catch (KeyStoreException e) {
                return 0;
            }
        }

        @Override
        public boolean engineIsKeyEntry(String alias) {
            try {
                return alias != null && ensureDelegate().isKeyEntry(alias);
            } catch (KeyStoreException e) {
                return false;
            }
        }

        @Override
        public boolean engineIsCertificateEntry(String alias) {
            try {
                return alias != null && ensureDelegate().isCertificateEntry(alias);
            } catch (KeyStoreException e) {
                return false;
            }
        }

        @Override
        public String engineGetCertificateAlias(Certificate cert) {
            try {
                return ensureDelegate().getCertificateAlias(cert);
            } catch (KeyStoreException e) {
                return null;
            }
        }

        @Override
        public void engineStore(OutputStream stream, char[] password)
                throws IOException, NoSuchAlgorithmException, CertificateException {
            try {
                if (stream != null) {
                    ensureDelegate().store(stream, password != null ? password : STORE_PASS);
                } else {
                    persist();
                }
            } catch (KeyStoreException e) {
                throw new IOException(e);
            }
        }

        @Override
        public void engineLoad(InputStream stream, char[] password)
                throws IOException, NoSuchAlgorithmException, CertificateException {
            if (stream != null) {
                try {
                    KeyStore ks = KeyStore.getInstance("PKCS12");
                    ks.load(stream, password != null ? password : STORE_PASS);
                    mDelegate = ks;
                } catch (KeyStoreException e) {
                    throw new IOException(e);
                }
            } else {
                ensureDelegate();
            }
        }
    }
}
