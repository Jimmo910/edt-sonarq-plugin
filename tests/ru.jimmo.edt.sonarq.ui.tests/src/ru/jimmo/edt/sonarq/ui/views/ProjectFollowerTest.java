/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.List;

import org.junit.Test;

/** Tests for {@link ProjectFollower}. */
public class ProjectFollowerTest
{
    private static final String TRADE = "Trade";

    private static final String SHOP = "Shop";

    private final ProjectFollower<String> follower = new ProjectFollower<>();

    @Test
    public void followsTheModuleAndTheSelection()
    {
        assertNull(follower.project());
        follower.projectSelected(SHOP);
        assertEquals(SHOP, follower.project());
        follower.moduleActivated(TRADE, "a");
        assertEquals(TRADE, follower.project());
        follower.projectSelected(SHOP);
        assertEquals(SHOP, follower.project());
        follower.moduleActivated(TRADE, "a");
        assertEquals("the user works in the module again", TRADE, follower.project());
    }

    @Test
    public void aChoiceStaysUntilAnotherModuleOfAnotherProjectIsOpened()
    {
        follower.moduleActivated(TRADE, "a");
        follower.choose(SHOP);
        follower.projectSelected(TRADE);
        assertEquals(SHOP, follower.project());
        follower.moduleActivated(TRADE, "a");
        assertEquals("going back to the editor is no wish", SHOP, follower.project());
        follower.moduleActivated(SHOP, "s");
        follower.projectSelected(TRADE);
        assertEquals("the choice still stands", SHOP, follower.project());
        follower.moduleActivated(TRADE, "b");
        assertEquals(TRADE, follower.project());
        follower.projectSelected(SHOP);
        assertEquals("and is over now", SHOP, follower.project());
    }

    @Test
    public void aClosedProjectIsForgotten()
    {
        follower.choose(SHOP);
        follower.retain(List.of(SHOP, TRADE));
        assertEquals(SHOP, follower.project());
        follower.retain(List.of(TRADE));
        assertNull(follower.project());
        follower.projectSelected(TRADE);
        assertEquals(TRADE, follower.project());
    }
}
