package android.accounts;

import android.content.Context;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class AccountManager {
    public static final String KEY_ACCOUNT_NAME = "authAccount";
    public static final String KEY_ACCOUNT_TYPE = "accountType";
    public static final String KEY_AUTHTOKEN = "authtoken";
    public static final String KEY_INTENT = "intent";

    private static final AccountManager sInstance = new AccountManager();
    private final List<Account> mAccounts = new ArrayList<>();
    private final Map<String, String> mPasswords = new LinkedHashMap<>();
    private final Map<String, String> mUserData = new LinkedHashMap<>();

    public static AccountManager get(Context context) { return sInstance; }

    public synchronized Account[] getAccounts() {
        return mAccounts.toArray(new Account[0]);
    }

    public synchronized Account[] getAccountsByType(String type) {
        if (type == null) return getAccounts();
        List<Account> out = new ArrayList<>();
        for (Account a : mAccounts) if (type.equals(a.type)) out.add(a);
        return out.toArray(new Account[0]);
    }

    public synchronized boolean addAccountExplicitly(Account account, String password, Bundle userdata) {
        if (account == null) return false;
        if (!mAccounts.contains(account)) mAccounts.add(account);
        if (password != null) mPasswords.put(account.type + ":" + account.name, password);
        return true;
    }

    public synchronized String getPassword(Account account) {
        if (account == null) return null;
        return mPasswords.get(account.type + ":" + account.name);
    }

    public synchronized void setPassword(Account account, String password) {
        if (account == null) return;
        String k = account.type + ":" + account.name;
        if (password == null) mPasswords.remove(k); else mPasswords.put(k, password);
    }

    public synchronized String getUserData(Account account, String key) {
        if (account == null || key == null) return null;
        return mUserData.get(account.type + ":" + account.name + ":" + key);
    }

    public synchronized void setUserData(Account account, String key, String value) {
        if (account == null || key == null) return;
        String k = account.type + ":" + account.name + ":" + key;
        if (value == null) mUserData.remove(k); else mUserData.put(k, value);
    }

    public AuthenticatorDescription[] getAuthenticatorTypes() {
        return new AuthenticatorDescription[0];
    }

    public void addOnAccountsUpdatedListener(OnAccountsUpdateListener listener, android.os.Handler handler, boolean updateImmediately) {}
    public void removeOnAccountsUpdatedListener(OnAccountsUpdateListener listener) {}
    public void invalidateAuthToken(String accountType, String authToken) {}
    public String peekAuthToken(Account account, String authTokenType) { return null; }
    public void setAuthToken(Account account, String authTokenType, String authToken) {}
}
