/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.Platform;

/**
 * Keeps the plug-in alive in a version of EDT whose classes are missing or different. The first {@link LinkageError} is
 * logged and ends the use of the store until a restart; only listeners are still removed. Nothing of EDT is loaded
 * before the first call.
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
     * Every listener EDT may hold, with the store that added it, so that it is removed also after a failure. Guarded by
     * itself.
     */
    private final Map<Consumer<IProject>, EdtProblemStore> listeners = new HashMap<>();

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
                removeListeners();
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

    /**
     * {@inheritDoc}
     *
     * @throws IllegalStateException if this version of EDT cannot do it, so that nobody takes the problems for removed
     */
    @Override
    public void removeAll(IProject project)
    {
        run(target -> target.removeAll(project));
        if (!isSupported())
        {
            throw new IllegalStateException("This version of EDT cannot remove the issues"); //$NON-NLS-1$
        }
    }

    @Override
    public void addListener(Consumer<IProject> listener)
    {
        run(target ->
        {
            // Before the call, because it can fail after EDT has got the listener.
            synchronized (listeners)
            {
                listeners.put(listener, target);
            }
            target.addListener(listener);
        });
    }

    @Override
    public void removeListener(Consumer<IProject> listener)
    {
        EdtProblemStore target;
        synchronized (listeners)
        {
            target = listeners.get(listener);
        }
        if (target == null)
        {
            return;
        }
        try
        {
            target.removeListener(listener);
            synchronized (listeners)
            {
                listeners.remove(listener);
            }
        }
        catch (LinkageError e)
        {
            fail(e);
        }
    }

    /** Takes every listener back after a failure. One that EDT does not give back now stays for the next try. */
    private void removeListeners()
    {
        List<Consumer<IProject>> added;
        synchronized (listeners)
        {
            added = List.copyOf(listeners.keySet());
        }
        for (Consumer<IProject> listener : added)
        {
            try
            {
                removeListener(listener);
            }
            catch (RuntimeException e)
            {
                Platform.getLog(SafeStore.class).info(e.getMessage(), e);
            }
        }
    }
}
