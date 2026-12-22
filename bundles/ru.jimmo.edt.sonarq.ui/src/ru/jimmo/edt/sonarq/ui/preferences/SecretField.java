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
 */
final class SecretField
{
    private final Text text;

    /** The address the shown secret was loaded for. */
    private String loadedFor = ""; //$NON-NLS-1$

    /** Whether the user has typed since the secret was loaded. */
    private boolean edited;

    private boolean loading;

    /**
     * @param parent a composite with a grid, not {@code null}
     */
    SecretField(Composite parent)
    {
        text = new Text(parent, SWT.BORDER | SWT.PASSWORD);
        text.addListener(SWT.Modify, _ -> edited |= !loading);
    }

    Text control()
    {
        return text;
    }

    String value()
    {
        return text.getText().trim();
    }

    boolean isEdited()
    {
        return edited;
    }

    /**
     * @param secret the stored secret, not {@code null}
     * @param address the address it belongs to, not {@code null}
     */
    void load(String secret, String address)
    {
        loading = true;
        text.setText(secret);
        loading = false;
        loadedFor = address;
        edited = false;
    }

    /**
     * @param address the address typed now, not {@code null}
     * @return whether the secret stored for it has to be shown
     */
    boolean isOutdated(String address)
    {
        return mayReload(loadedFor, address, edited);
    }

    /**
     * @param loadedFor the address the shown secret was loaded for, not {@code null}
     * @param address the address typed now, not {@code null}
     * @param edited whether the user typed in the field since
     * @return whether the stored secret may replace the shown one. The address field loses the focus before OK is
     *     pressed, so a typed secret would be lost otherwise
     */
    static boolean mayReload(String loadedFor, String address, boolean edited)
    {
        return !edited && !loadedFor.equals(address);
    }
}
