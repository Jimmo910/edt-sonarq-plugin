/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import java.util.List;

import org.junit.Test;

import ru.jimmo.edt.sonarq.ui.issues.OriginKind;

/** The icons of the origins, checked without a display. */
public class IssueIconsTest
{
    @Test
    public void theCheckOnThisComputerHasAnIconOfItsOwn()
    {
        for (OriginKind origin : OriginKind.values())
        {
            if (origin != OriginKind.CHECK)
            {
                assertNotEquals(IssueIcons.name(origin), IssueIcons.name(OriginKind.CHECK));
            }
        }
    }

    @Test
    public void everyOriginHasItsIconInBothThemesAndSizes()
    {
        for (OriginKind origin : OriginKind.values())
        {
            for (String theme : List.of("light/", "dark/")) //$NON-NLS-1$ //$NON-NLS-2$
            {
                for (String size : List.of(".png", "@2x.png")) //$NON-NLS-1$ //$NON-NLS-2$
                {
                    String path = "/icons/issues/" + theme + IssueIcons.name(origin) + size; //$NON-NLS-1$
                    assertNotNull(path, IssueIcons.class.getResource(path));
                }
            }
        }
    }
}
