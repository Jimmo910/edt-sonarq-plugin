/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.settings;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A secure storage in memory that can be locked: then nothing can be read, as without the master password. */
public final class MemorySecrets implements SecureTokenStore.ISecretNode
{
    private final Map<String, String> stored = new HashMap<>();

    private boolean locked;

    /** Returns a store over this storage. */
    public SecureTokenStore store()
    {
        return new SecureTokenStore(this);
    }

    /** Makes the values unreadable or readable. */
    public void setLocked(boolean newLocked)
    {
        locked = newLocked;
    }

    @Override
    public String get(String key)
    {
        return locked ? "" : stored.getOrDefault(key, "");
    }

    @Override
    public void put(String key, String value, boolean encrypt)
    {
        stored.put(key, value);
    }

    @Override
    public void remove(String key)
    {
        stored.remove(key);
    }

    @Override
    public List<String> keys()
    {
        return List.copyOf(stored.keySet());
    }
}
