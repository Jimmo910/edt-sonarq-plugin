/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.eclipse.core.resources.IMarker;
import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.IExtension;
import org.eclipse.core.runtime.Platform;
import org.eclipse.ui.texteditor.AnnotationTypeLookup;
import org.eclipse.ui.texteditor.DefaultMarkerAnnotationAccess;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.ui.editors.SonarAnnotation;
import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;
import ru.jimmo.edt.sonarq.ui.views.IssuesView;
import ru.jimmo.edt.sonarq.ui.views.ShowIssuesHandler;

/**
 * Verifies that the plug-in's preference and property pages are registered in the extension registry.
 */
public class PluginContributionTest
{
    @Test
    public void preferencePageIsRegistered()
    {
        assertTrue(extensionIds("org.eclipse.ui.preferencePages").contains("ru.jimmo.edt.sonarq.ui.preferences.main"));
    }

    @Test
    public void propertyPageIsRegistered()
    {
        assertTrue(extensionIds("org.eclipse.ui.propertyPages").contains("ru.jimmo.edt.sonarq.ui.properties.project"));
    }

    @Test
    public void bslChecksPreferencePageIsRegisteredUnderMainCategory()
    {
        boolean found = false;
        for (IConfigurationElement element : Platform.getExtensionRegistry()
            .getConfigurationElementsFor("org.eclipse.ui.preferencePages"))
        {
            if ("ru.jimmo.edt.sonarq.ui.preferences.bslChecks".equals(element.getAttribute("id")))
            {
                assertEquals("ru.jimmo.edt.sonarq.ui.preferences.main", element.getAttribute("category"));
                found = true;
            }
        }
        assertTrue(found);
    }

    @Test
    public void issuesViewIsRegistered()
    {
        assertTrue(extensionIds("org.eclipse.ui.views").contains("ru.jimmo.edt.sonarq.ui.views.issues"));
    }

    /** Everything named in plugin.xml has to exist, or the workbench fails only when the user needs it. */
    @Test
    public void theClassesOfTheExtensionsExist() throws ReflectiveOperationException
    {
        for (String point : List.of("org.eclipse.ui.views", "org.eclipse.ui.preferencePages",
            "org.eclipse.ui.propertyPages", "org.eclipse.ui.startup"))
        {
            for (IConfigurationElement element : Platform.getExtensionRegistry().getConfigurationElementsFor(point))
            {
                String name = element.getAttribute("class");
                if (name != null && name.startsWith(SonarqPlugin.PLUGIN_ID))
                {
                    assertNotNull(SonarqPlugin.class.getClassLoader().loadClass(name));
                }
            }
        }
        assertNotNull(SonarqPlugin.class.getClassLoader().loadClass(ShowIssuesHandler.class.getName()));
    }

    @Test
    public void theViewIsOfferedInThePerspectiveOfEdtButNotForcedOpen()
    {
        boolean shortcut = false;
        boolean place = false;
        for (IConfigurationElement extension : Platform.getExtensionRegistry()
            .getConfigurationElementsFor("org.eclipse.ui.perspectiveExtensions"))
        {
            if (!"com._1c.g5.v8.dt.ui2.perspective".equals(extension.getAttribute("targetID")))
            {
                continue;
            }
            for (IConfigurationElement part : extension.getChildren())
            {
                if (IssuesView.VIEW_ID.equals(part.getAttribute("id")))
                {
                    shortcut |= "viewShortcut".equals(part.getName());
                    place |= "view".equals(part.getName()) && "false".equals(part.getAttribute("visible"));
                }
            }
        }
        assertTrue(shortcut);
        assertTrue(place);
    }

    @Test
    public void markerTypeIsRegistered()
    {
        IExtension extension = Platform.getExtensionRegistry().getExtension(
            "org.eclipse.core.resources.markers", "ru.jimmo.edt.sonarq.ui.issue");
        assertNotNull(extension);
    }

    @Test
    public void startupIsRegistered()
    {
        boolean found = false;
        for (IConfigurationElement element : Platform.getExtensionRegistry()
            .getConfigurationElementsFor("org.eclipse.ui.startup"))
        {
            if ("ru.jimmo.edt.sonarq.ui.SonarqStartup".equals(element.getAttribute("class")))
            {
                found = true;
            }
        }
        assertTrue(found);
    }

    @Test
    public void markersGetTheAnnotationTypesOfThisPlugin()
    {
        AnnotationTypeLookup lookup = new AnnotationTypeLookup();
        assertEquals(SonarAnnotation.TYPE_IMPORTANT,
            lookup.getAnnotationType(IssueMarkers.MARKER_TYPE, IMarker.SEVERITY_WARNING));
        assertEquals(SonarAnnotation.TYPE_OTHER,
            lookup.getAnnotationType(IssueMarkers.MARKER_TYPE, IMarker.SEVERITY_INFO));
        for (SonarSeverity severity : SonarSeverity.values())
        {
            assertEquals("a marker looks like an issue shown directly", SonarAnnotation.typeOf(severity),
                lookup.getAnnotationType(IssueMarkers.MARKER_TYPE, IssueMarkers.toMarkerSeverity(severity)));
        }
    }

    /** The hover on the ruler of the module editor shows tasks, the problem hover over the text does not. */
    @Test
    public void issuesAreShownOnTheRulerButAreNoProblemsOfTheEditor()
    {
        DefaultMarkerAnnotationAccess access = new DefaultMarkerAnnotationAccess();
        for (String type : List.of(SonarAnnotation.TYPE_IMPORTANT, SonarAnnotation.TYPE_OTHER))
        {
            assertTrue(access.isSubtype(type, "org.eclipse.ui.workbench.texteditor.task"));
            assertFalse(access.isSubtype(type, "org.eclipse.ui.workbench.texteditor.error"));
            assertFalse(access.isSubtype(type, "org.eclipse.ui.workbench.texteditor.warning"));
            assertFalse(access.isSubtype(type, "org.eclipse.ui.workbench.texteditor.info"));
        }
    }

    @Test
    public void annotationTypesHaveTheirOwnLook()
    {
        Set<String> types = new HashSet<>();
        for (IConfigurationElement element : Platform.getExtensionRegistry()
            .getConfigurationElementsFor("org.eclipse.ui.editors.markerAnnotationSpecification"))
        {
            String type = element.getAttribute("annotationType");
            if (type != null && type.startsWith(SonarqPlugin.PLUGIN_ID))
            {
                types.add(type);
                assertEquals("SQUIGGLES", element.getAttribute("textStylePreferenceValue"));
                assertNotNull(getClass().getResource('/' + element.getAttribute("icon")));
            }
        }
        assertEquals(Set.of(SonarAnnotation.TYPE_IMPORTANT, SonarAnnotation.TYPE_OTHER), types);
    }

    private static Set<String> extensionIds(String point)
    {
        Set<String> ids = new HashSet<>();
        for (IConfigurationElement element : Platform.getExtensionRegistry().getConfigurationElementsFor(point))
        {
            String id = element.getAttribute("id");
            if (id != null && id.startsWith(SonarqPlugin.PLUGIN_ID))
            {
                ids.add(id);
            }
        }
        return ids;
    }
}
