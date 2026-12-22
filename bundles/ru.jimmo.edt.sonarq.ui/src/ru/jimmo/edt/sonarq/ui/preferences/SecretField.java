/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Text;

/**
 * A field for a secret that is stored for an address. When the address changes, the secret of the new one is shown, so
 * that a secret never goes to another server; but what the user typed is never replaced.
 *
 * <p>The stored secret may be missing here because the secure storage could not be read. So an untouched field says
 * nothing about it, and only an edited one is stored.
 */
final class SecretField
{
    private final Text text;

    /** The secret that was loaded last. */
    private String loaded = ""; //$NON-NLS-1$

    /** The address it was loaded for. */
    private String loadedFor = ""; //$NON-NLS-1$

    /**
     * @param parent a composite with a grid, not {@code null}
     */
    SecretField(Composite parent)
    {
        text = new Text(parent, SWT.BORDER | SWT.PASSWORD);
    }

    Text control()
    {
        return text;
    }

    String value()
    {
        return text.getText().trim();
    }

    /**
     * @return whether the user has changed the loaded secret
     */
    boolean isEdited()
    {
        return !value().equals(loaded);
    }

    /**
     * @param secret the stored secret, not {@code null}
     * @param address the address it belongs to, not {@code null}
     */
    void load(String secret, String address)
    {
        text.setText(secret);
        loaded = value();
        loadedFor = address;
    }

    /**
     * Records that the text was stored. The page may stay open, because something else could not be saved.
     *
     * @param address the address it was stored for, not {@code null}
     */
    void stored(String address)
    {
        loaded = value();
        loadedFor = address;
    }

    /**
     * @param address the address typed now, not {@code null}
     * @return whether the field says nothing about this address: it shows the secret of another one, or that one was
     *     deleted from the field
     */
    boolean isOutdated(String address)
    {
        return !loadedFor.equals(address) && (value().isEmpty() || !isEdited());
    }

    /**
     * @param address the address typed now, not {@code null}
     * @return whether the text has to be stored for it; an empty one removes the stored secret
     */
    boolean isToBeStored(String address)
    {
        return isEdited() && !isOutdated(address);
    }
}
