/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.scope.SubsystemNode;

/**
 * The selected subsystems of the property page. The subsystem tree is read in the background, so the stored
 * selection has to survive a page that is closed with OK before the tree is there.
 */
final class SubsystemSelection
{
    /** The selection while the tree has nothing to check. */
    private List<String> stored;

    private boolean treeShown;

    SubsystemSelection(List<String> stored)
    {
        this.stored = List.copyOf(stored);
    }

    /**
     * Returns the selected names.
     *
     * @param checkedNames the names checked in the tree, ignored while the tree is not shown
     * @return the names, never {@code null}
     */
    List<String> names(List<String> checkedNames)
    {
        return treeShown ? checkedNames : stored;
    }

    /**
     * Takes a tree that is about to be shown.
     *
     * @param roots the new tree; an empty one has nothing to check, so the selection is kept as it is
     * @param checkedNames the names checked in the tree shown so far
     * @return the nodes to check in the new tree, never {@code null}
     */
    List<SubsystemNode> show(List<SubsystemNode> roots, List<String> checkedNames)
    {
        stored = List.copyOf(names(checkedNames));
        treeShown = !roots.isEmpty();
        List<SubsystemNode> matching = new ArrayList<>();
        collectMatching(roots, new HashSet<>(stored), matching);
        return matching;
    }

    private static void collectMatching(List<SubsystemNode> nodes, Set<String> names, List<SubsystemNode> result)
    {
        for (SubsystemNode node : nodes)
        {
            if (names.contains(node.name()))
            {
                result.add(node);
            }
            collectMatching(node.children(), names, result);
        }
    }
}
