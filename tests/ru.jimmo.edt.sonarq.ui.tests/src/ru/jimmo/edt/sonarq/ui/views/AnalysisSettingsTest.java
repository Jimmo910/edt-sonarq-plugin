/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Optional;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.session.ServerProject;

/** Tests for {@link AnalysisSettings}. */
public class AnalysisSettingsTest
{
    private static final String SERVER = "https://sonar.example.com";

    private static final String OTHER = "https://other.example.com";

    private static final ProjectBinding NONE = new ProjectBinding("", "", "");

    private static final ProjectBinding BINDING = new ProjectBinding("trade", "", "conf");

    private static final ServerProject WANTED = new ServerProject(SERVER, BINDING);

    private static final SonarConnection CONNECTION = SonarConnection.of(SERVER, "secret", 30);

    private SonarConnection connection = CONNECTION;

    private ProjectBinding stored = BINDING;

    private ServerProject current = WANTED;

    private final AnalysisSettings settings =
        new AnalysisSettings(() -> Optional.ofNullable(connection), serverUrl -> stored, () -> current);

    @Test
    public void unchangedSettingsGiveTheConnection()
    {
        assertEquals(Optional.of(CONNECTION), settings.connectionTo(WANTED));
        assertTrue(settings.isUnchanged(WANTED, CONNECTION));
        stored = NONE;
        assertTrue("found, but its prefix is not verified", settings.isUnchanged(WANTED, CONNECTION));
    }

    /** The key of the project may exist there too. */
    @Test
    public void anotherServerIsNeverUsedWithThisBinding()
    {
        connection = SonarConnection.of(OTHER, "secret", 30);
        assertEquals("the session does not know it yet", Optional.empty(), settings.connectionTo(WANTED));
        current = new ServerProject(OTHER, BINDING);
        assertEquals("the session knows it already", Optional.empty(), settings.connectionTo(WANTED));
        connection = null;
        assertEquals(Optional.empty(), settings.connectionTo(WANTED));
    }

    @Test
    public void anyOtherChangeCountsToo()
    {
        connection = SonarConnection.of(SERVER, "another", 30);
        assertFalse("the token", settings.isUnchanged(WANTED, CONNECTION));
        connection = CONNECTION;
        stored = new ProjectBinding("trade", "release", "conf");
        assertFalse("the branch", settings.isUnchanged(WANTED, CONNECTION));
        stored = BINDING;
        current = null;
        assertFalse("without a server", settings.isUnchanged(WANTED, CONNECTION));
    }
}
