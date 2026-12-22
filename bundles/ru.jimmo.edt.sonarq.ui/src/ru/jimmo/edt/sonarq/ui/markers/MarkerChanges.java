/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;

/**
 * What has to be done to turn the markers of one file into the wanted ones. A marker of the same issue is changed
 * instead of being deleted and created again, one that is right already is not mentioned.
 *
 * @param created the attributes of the markers to create, not {@code null}
 * @param updated the new attributes by marker id, not {@code null}
 * @param deleted the ids of the markers to delete, not {@code null}
 */
public record MarkerChanges(List<Map<String, Object>> created, Map<Long, Map<String, Object>> updated,
    List<Long> deleted)
{
    /**
     * Compares markers.
     *
     * @param existing the attributes of the present markers by marker id, not {@code null}
     * @param wanted the attributes of the wanted markers, not {@code null}
     * @return the difference, never {@code null}
     */
    public static MarkerChanges between(Map<Long, Map<String, Object>> existing,
        Collection<Map<String, Object>> wanted)
    {
        Map<Object, Deque<Long>> byKey = new HashMap<>();
        existing.forEach((id, attributes) -> byKey
            .computeIfAbsent(attributes.get(IssueMarkers.ATTR_ISSUE_KEY), key -> new ArrayDeque<>()).add(id));
        // Two issues may share a key, so equal markers are taken out before others are changed.
        List<Map<String, Object>> different = new ArrayList<>();
        for (Map<String, Object> attributes : wanted)
        {
            Deque<Long> candidates = byKey.get(attributes.get(IssueMarkers.ATTR_ISSUE_KEY));
            if (candidates == null || !candidates.removeIf(new FirstEqual(existing, attributes)))
            {
                different.add(attributes);
            }
        }
        List<Map<String, Object>> created = new ArrayList<>();
        Map<Long, Map<String, Object>> updated = new HashMap<>();
        for (Map<String, Object> attributes : different)
        {
            Deque<Long> candidates = byKey.get(attributes.get(IssueMarkers.ATTR_ISSUE_KEY));
            Long id = candidates != null ? candidates.poll() : null;
            if (id != null)
            {
                updated.put(id, attributes);
            }
            else
            {
                created.add(attributes);
            }
        }
        List<Long> deleted = byKey.values().stream().flatMap(Collection::stream).toList();
        return new MarkerChanges(created, updated, deleted);
    }

    /**
     * @param file the file, not {@code null}
     * @return the attributes of its present markers of SonarQube issues by marker id, never {@code null}
     * @throws CoreException when the markers cannot be read, for example because one was deleted meanwhile
     */
    static Map<Long, Map<String, Object>> present(IFile file) throws CoreException
    {
        Map<Long, Map<String, Object>> present = new HashMap<>();
        for (IMarker marker : file.findMarkers(IssueMarkers.MARKER_TYPE, true, IResource.DEPTH_ZERO))
        {
            Map<String, Object> attributes = marker.getAttributes();
            present.put(marker.getId(), attributes != null ? attributes : Map.of());
        }
        return present;
    }

    /**
     * Writes the changes. Must run in a workspace operation.
     *
     * @param file the file the markers belong to, not {@code null}
     * @throws CoreException when a marker cannot be written
     */
    void apply(IFile file) throws CoreException
    {
        for (long id : deleted)
        {
            file.getMarker(id).delete();
        }
        for (Map.Entry<Long, Map<String, Object>> marker : updated.entrySet())
        {
            file.getMarker(marker.getKey()).setAttributes(marker.getValue());
        }
        for (Map<String, Object> attributes : created)
        {
            file.createMarker(IssueMarkers.MARKER_TYPE, attributes);
        }
    }

    /**
     * @return whether the markers are right as they are
     */
    public boolean isEmpty()
    {
        return created.isEmpty() && updated.isEmpty() && deleted.isEmpty();
    }

    /** Accepts the first marker that has the attributes and no other one. */
    private static final class FirstEqual implements Predicate<Long>
    {
        private final Map<Long, Map<String, Object>> existing;

        private final Map<String, Object> attributes;

        private boolean found;

        FirstEqual(Map<Long, Map<String, Object>> existing, Map<String, Object> attributes)
        {
            this.existing = existing;
            this.attributes = attributes;
        }

        @Override
        public boolean test(Long id)
        {
            if (found || !attributes.equals(existing.get(id)))
            {
                return false;
            }
            found = true;
            return true;
        }
    }
}
