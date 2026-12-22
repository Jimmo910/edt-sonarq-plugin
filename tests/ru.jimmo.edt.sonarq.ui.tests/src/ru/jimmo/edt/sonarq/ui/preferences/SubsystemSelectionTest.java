/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertEquals;

import java.util.List;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.scope.SubsystemNode;

/** Tests for {@link SubsystemSelection}. */
public class SubsystemSelectionTest
{
    private static final SubsystemNode NESTED = new SubsystemNode("Цены", List.of());

    private static final SubsystemNode SALES = new SubsystemNode("Продажи", List.of(NESTED));

    private static final SubsystemNode STOCK = new SubsystemNode("Склад", List.of());

    private final SubsystemSelection selection = new SubsystemSelection(List.of("Цены", "Склад"));

    @Test
    public void theStoredNamesAreKeptUntilTheTreeIsShown()
    {
        assertEquals(List.of("Цены", "Склад"), selection.names(List.of()));
    }

    @Test
    public void theStoredNamesAreCheckedAtAnyDepth()
    {
        assertEquals(List.of(NESTED, STOCK), selection.show(List.of(SALES, STOCK), List.of()));
    }

    @Test
    public void theCheckedNamesCountOnceTheTreeIsShown()
    {
        selection.show(List.of(SALES, STOCK), List.of());
        assertEquals(List.of("Продажи"), selection.names(List.of("Продажи")));
        assertEquals(List.of(), selection.names(List.of()));
    }

    @Test
    public void aReloadKeepsWhatIsCheckedNow()
    {
        selection.show(List.of(SALES, STOCK), List.of());
        assertEquals(List.of(SALES), selection.show(List.of(SALES, STOCK), List.of("Продажи")));
    }

    @Test
    public void anEmptyTreeDoesNotLoseTheNames()
    {
        selection.show(List.of(), List.of());
        assertEquals(List.of("Цены", "Склад"), selection.names(List.of()));
        selection.show(List.of(SALES), List.of());
        selection.show(List.of(), List.of("Продажи"));
        assertEquals(List.of("Продажи"), selection.names(List.of()));
    }
}
