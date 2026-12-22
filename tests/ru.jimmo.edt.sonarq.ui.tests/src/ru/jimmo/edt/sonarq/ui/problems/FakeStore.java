/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.eclipse.core.resources.IProject;

/**
 * Behaves like the store of EDT: it keeps the markers of everybody, replaces those of this plug-in by their id only,
 * and a check by EDT replaces all markers of a module.
 */
class FakeStore implements EdtProblemStore
{
    /** A marker with the id of its check. */
    record Entry(String check, EdtProblem problem)
    {
    }

    State state = State.READY;

    /** Loses everything that is written, as a hostile store would. */
    boolean forgetful;

    RuntimeException failure;

    final Map<String, List<Entry>> entries = new HashMap<>();

    /** The number of modules in every write. */
    final List<Integer> writes = new ArrayList<>();

    /** How many of the next writes fail without a change. */
    int failedWrites;

    /** Runs once when the store is asked for its state after a read, which is directly before a write. */
    Runnable beforeWrite;

    int reads;

    int calls;

    final List<Consumer<IProject>> listeners = new CopyOnWriteArrayList<>();

    private final IProject project;

    FakeStore(IProject project)
    {
        this.project = project;
    }

    /** EDT checks a module and replaces everything it has there. */
    void checkedByEdt(String path, String... messages)
    {
        List<Entry> found = new ArrayList<>();
        for (String message : messages)
        {
            found.add(new Entry("SU1", new EdtProblem(1, 0, 1, EdtProblem.Level.MAJOR, message)));
        }
        entries.put(path, found);
        tell();
    }

    List<String> messages(String check)
    {
        return entries.values().stream().flatMap(List::stream).filter(entry -> entry.check().equals(check))
            .map(entry -> entry.problem().message()).sorted().toList();
    }

    private void tell()
    {
        listeners.forEach(listener -> listener.accept(project));
    }

    private void enter()
    {
        calls++;
        if (failure != null)
        {
            throw failure;
        }
    }

    @Override
    public State state(IProject where)
    {
        enter();
        if (beforeWrite != null && reads > 0)
        {
            Runnable action = beforeWrite;
            beforeWrite = null;
            action.run();
        }
        return state;
    }

    @Override
    public Map<String, List<EdtProblem>> read(IProject where)
    {
        enter();
        reads++;
        Map<String, List<EdtProblem>> own = new HashMap<>();
        entries.forEach((path, list) ->
        {
            List<EdtProblem> problems = list.stream().filter(entry -> entry.check().equals(MarkerStore.MARK))
                .map(Entry::problem).sorted(ProblemList.ORDER).toList();
            if (!problems.isEmpty())
            {
                own.put(path, problems);
            }
        });
        return own;
    }

    @Override
    public void write(IProject where, Map<String, List<EdtProblem>> problems)
    {
        enter();
        if (failedWrites > 0)
        {
            failedWrites--;
            throw new IllegalStateException("The write failed");
        }
        writes.add(problems.size());
        problems.forEach((path, list) ->
        {
            List<Entry> present = entries.computeIfAbsent(path, key -> new ArrayList<>());
            present.removeIf(entry -> entry.check().equals(MarkerStore.MARK));
            if (!forgetful)
            {
                list.forEach(problem -> present.add(new Entry(MarkerStore.MARK, problem)));
            }
        });
        tell();
    }

    @Override
    public void removeAll(IProject where)
    {
        enter();
        entries.values().forEach(list -> list.removeIf(entry -> entry.check().equals(MarkerStore.MARK)));
        tell();
    }

    @Override
    public void addListener(Consumer<IProject> listener)
    {
        enter();
        listeners.add(listener);
    }

    @Override
    public void removeListener(Consumer<IProject> listener)
    {
        enter();
        listeners.remove(listener);
    }
}
