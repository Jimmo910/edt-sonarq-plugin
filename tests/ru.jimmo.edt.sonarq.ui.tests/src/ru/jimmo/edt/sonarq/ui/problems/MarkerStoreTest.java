/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.junit.Test;

import com._1c.g5.v8.dt.validation.marker.Marker;
import com._1c.g5.v8.dt.validation.marker.MarkerSeverity;
import com._1c.g5.v8.dt.validation.marker.MarkerUpdateBatch;
import com._1c.g5.v8.dt.validation.marker.StandardExtraInfo;

/** Tests for {@link MarkerStore} with the classes of the real EDT, but without its services. */
public class MarkerStoreTest
{
    private static final EdtProblem PROBLEM =
        new EdtProblem(12, 340, 5, EdtProblem.Level.CRITICAL, "SonarQube: message [bsl:Rule]");

    private final IProject project = ResourcesPlugin.getWorkspace().getRoot().getProject("Проект 1");

    @Test
    public void thisVersionOfEdtIsSupported()
    {
        assertTrue(new SafeStore(() -> new MarkerStore()).isSupported());
    }

    @Test
    public void aWriteNamesTheModuleAndTheOwnMarkOnly()
    {
        MarkerUpdateBatch batch = MarkerStore.batchOf(project,
            Map.of("src/CommonModules/Общий модуль/Module.bsl", List.of(PROBLEM)));
        assertEquals(1, batch.getAddTasks().size());
        MarkerUpdateBatch.AddMarkersTask task = batch.getAddTasks().get(0);
        assertEquals("the id EDT uses for the module", "/Проект 1/src/CommonModules/Общий модуль/Module.bsl",
            task.getObjectId());
        assertEquals(MarkerStore.MARK, task.getCheckId());
        assertNull(task.getSourceId());
        Marker marker = task.getMarkers()[0];
        assertEquals("the marker is found under the same id", task.getObjectId(), marker.getMarkerObjectId());
        assertEquals(MarkerStore.MARK, marker.getCheckId());
        assertEquals(MarkerSeverity.CRITICAL, marker.getSeverity());
        assertEquals("BslEditor", marker.getSourceType());
        String target = marker.getExtraInfo().get(StandardExtraInfo.TEXT_URI_TO_PROBLEM);
        assertTrue(target, target.startsWith("platform:/resource/") && target.endsWith("Module.bsl#/0"));
    }

    @Test
    public void aMarkerKeepsTheProblem()
    {
        Marker marker = MarkerStore.batchOf(project, Map.of("a.bsl", List.of(PROBLEM))).getAddTasks().get(0)
            .getMarkers()[0];
        assertEquals(PROBLEM, MarkerStore.problemOf(marker));
    }

    @Test
    public void theMarkIsNoCheckOfEdt()
    {
        assertFalse(MarkerStore.MARK.matches("SU\\d+"));
        assertFalse(MarkerStore.MARK.substring(2).matches("[+-]?\\d+"));
    }
}
