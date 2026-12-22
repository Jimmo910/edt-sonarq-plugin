/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.scope.SubsystemNode;

/**
 * The selected subsystems of the property page. The subsystem tree is read in the background and may be
 * incomplete, so a stored name is given up only when the user unchecks it: a page closed before the tree is
 * there keeps the stored names, and names absent from the tree are shown in it as missing.
 */
final class SubsystemSelection
{
    private final List<String> stored;

    private final Set<String> missing = new LinkedHashSet<>();

    private boolean treeShown;

    SubsystemSelection(List<String> stored)
    {
        this.stored = List.copyOf(stored);
    }

    /**
     * What to show in the tree.
     *
     * @param roots the top-level nodes, the missing ones last
     * @param checked the nodes to check, at any depth
     */
    record Tree(List<SubsystemNode> roots, List<SubsystemNode> checked)
    {
    }

    /**
     * Returns the selected names.
     *
     * @param checkedNames the names checked in the tree, ignored while no tree is shown
     * @return the names, never {@code null}
     */
    List<String> names(List<String> checkedNames)
    {
        return treeShown ? checkedNames : stored;
    }

    /**
     * Takes the subsystems that were read.
     *
     * @param read the top-level subsystems, not {@code null}
     * @param checkedNames the names checked in the tree shown so far
     * @return the tree to show, never {@code null}
     */
    Tree show(List<SubsystemNode> read, List<String> checkedNames)
    {
        List<String> selected = names(checkedNames);
        List<SubsystemNode> checked = new ArrayList<>();
        collectMatching(read, new HashSet<>(selected), checked);
        missing.clear();
        missing.addAll(selected);
        checked.forEach(node -> missing.remove(node.name()));
        List<SubsystemNode> roots = new ArrayList<>(read);
        for (String name : missing)
        {
            SubsystemNode node = new SubsystemNode(name, List.of());
            roots.add(node);
            checked.add(node);
        }
        treeShown = true;
        return new Tree(roots, checked);
    }

    /**
     * Tells whether a subsystem of the shown tree is selected but was not found in the project.
     *
     * @param node the node, not {@code null}
     * @return {@code true} for a missing subsystem
     */
    boolean isMissing(SubsystemNode node)
    {
        return missing.contains(node.name());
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
