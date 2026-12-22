/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;

/** Drops a menu of alternatives below a button. */
final class Menus
{
    private Menus()
    {
    }

    /**
     * @param <T> the type of the alternatives
     * @param owner the button, not {@code null}
     * @param choices the alternatives, not {@code null}
     * @param label gives the text of one, not {@code null}
     * @param current tells which one is chosen now, not {@code null}
     * @param chosen receives the choice of the user, not {@code null}
     */
    static <T> void drop(Control owner, List<T> choices, Function<T, String> label, Predicate<T> current,
        Consumer<T> chosen)
    {
        Menu menu = new Menu(owner);
        for (T choice : choices)
        {
            MenuItem item = new MenuItem(menu, SWT.RADIO);
            item.setText(label.apply(choice).replace("&", "&&")); //$NON-NLS-1$ //$NON-NLS-2$
            item.setSelection(current.test(choice));
            item.addListener(SWT.Selection, _ ->
            {
                if (item.getSelection() && !current.test(choice))
                {
                    chosen.accept(choice);
                }
            });
        }
        // The selection arrives after the menu is hidden, so it is disposed later.
        menu.addListener(SWT.Hide, _ -> owner.getDisplay().asyncExec(menu::dispose));
        menu.setLocation(owner.toDisplay(0, owner.getSize().y + 1));
        menu.setVisible(true);
    }
}
