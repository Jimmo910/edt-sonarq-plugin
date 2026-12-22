/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.Platform;

/**
 * Keeps the plug-in alive in a version of EDT whose classes are missing or different. The first {@link LinkageError} is
 * logged and ends the use of the store until a restart. Nothing of EDT is loaded before the first call.
 */
final class SafeStore implements EdtProblemStore
{
    // Not a method reference: that would link the class here.
    private static final SafeStore EDT = new SafeStore(() -> new MarkerStore());

    private final Supplier<EdtProblemStore> factory;

    /** Guarded by {@code this}, as the flag. */
    private EdtProblemStore store;

    private boolean failed;

    /**
     * @param factory creates the store, may fail with a {@link LinkageError}, not {@code null}
     */
    SafeStore(Supplier<EdtProblemStore> factory)
    {
        this.factory = factory;
    }

    /**
     * @return the store of the running EDT, never {@code null}
     */
    static SafeStore ofEdt()
    {
        return EDT;
    }

    /**
     * @return whether this version of EDT has a store the plug-in knows; loads its classes
     */
    boolean isSupported()
    {
        return get() != null;
    }

    private synchronized EdtProblemStore get()
    {
        if (store == null && !failed)
        {
            try
            {
                store = factory.get();
            }
            catch (LinkageError e)
            {
                fail(e);
            }
        }
        return store;
    }

    private synchronized void fail(LinkageError error)
    {
        store = null;
        if (!failed)
        {
            failed = true;
            Platform.getLog(SafeStore.class).warn(
                "This version of EDT cannot show issues in the Configuration Problems view", error); //$NON-NLS-1$
        }
    }

    private <T> T call(Function<EdtProblemStore, T> action, T otherwise)
    {
        EdtProblemStore target = get();
        if (target != null)
        {
            try
            {
                return action.apply(target);
            }
            catch (LinkageError e)
            {
                fail(e);
            }
        }
        return otherwise;
    }

    private void run(Consumer<EdtProblemStore> action)
    {
        call(target ->
        {
            action.accept(target);
            return null;
        }, null);
    }

    @Override
    public State state(IProject project)
    {
        return call(target -> target.state(project), State.UNSUPPORTED);
    }

    @Override
    public Map<String, List<EdtProblem>> read(IProject project)
    {
        return call(target -> target.read(project), Map.of());
    }

    @Override
    public void write(IProject project, Map<String, List<EdtProblem>> problems)
    {
        run(target -> target.write(project, problems));
    }

    @Override
    public void removeAll(IProject project)
    {
        run(target -> target.removeAll(project));
    }

    @Override
    public void addListener(Consumer<IProject> listener)
    {
        run(target -> target.addListener(listener));
    }

    @Override
    public void removeListener(Consumer<IProject> listener)
    {
        run(target -> target.removeListener(listener));
    }
}
