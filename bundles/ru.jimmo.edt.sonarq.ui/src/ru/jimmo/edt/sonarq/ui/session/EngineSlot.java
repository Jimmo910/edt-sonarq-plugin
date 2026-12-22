/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Lets at most one session of the workspace run an engine: that of the active project. An engine takes gigabytes and a
 * minute to start, so another project gets it only when it has something to analyse and stays active for a while.
 *
 * <p>All methods may be called from any thread. Clients are called without locks held.
 */
public final class EngineSlot
{
    /** How long another project has to stay active before the running engine is given up for it, in milliseconds. */
    static final long SWITCH_DELAY = 5_000;

    private final SessionScheduler scheduler;

    /** Those who want the engine and do not have it. Guarded by {@code this}, as everything below. */
    private final Set<Client> waiting = new LinkedHashSet<>();

    private Client owner;

    private boolean revoked;

    private Client active;

    private SessionScheduler.Timer timer;

    private boolean closed;

    /**
     * @param scheduler measures the time, not {@code null}
     */
    public EngineSlot(SessionScheduler scheduler)
    {
        this.scheduler = scheduler;
    }

    /**
     * Asks for the engine. The answer is {@link Client#granted()}, as soon as the client is the active one and nobody
     * else runs an engine.
     *
     * @param client the client, not {@code null}
     */
    void request(Client client)
    {
        synchronized (this)
        {
            if (closed || client == owner || !waiting.add(client))
            {
                return;
            }
        }
        plan();
    }

    /**
     * Gives the engine back or withdraws the request. To be called when the process has ended.
     *
     * @param client the client, not {@code null}
     */
    void release(Client client)
    {
        synchronized (this)
        {
            boolean withdrawn = waiting.remove(client);
            if (client == owner)
            {
                owner = null;
                revoked = false;
            }
            else if (!withdrawn)
            {
                return;
            }
        }
        plan();
    }

    /**
     * @param client the client, not {@code null}
     * @return whether it has the engine now
     */
    synchronized boolean isOwner(Client client)
    {
        return client == owner;
    }

    /**
     * @param client the client of the project the user works in, or {@code null}
     */
    void setActive(Client client)
    {
        synchronized (this)
        {
            if (active == client)
            {
                return;
            }
            active = client;
        }
        plan();
    }

    /** Gives the engine to nobody any more. */
    synchronized void close()
    {
        closed = true;
        waiting.clear();
        cancelTimer();
    }

    private void plan()
    {
        synchronized (this)
        {
            cancelTimer();
            if (active == null || !waiting.contains(active) || revoked)
            {
                return;
            }
            if (owner != null)
            {
                timer = scheduler.schedule(this::switchOwner, SWITCH_DELAY);
                return;
            }
        }
        switchOwner();
    }

    private void switchOwner()
    {
        Client granted = null;
        Client giving = null;
        synchronized (this)
        {
            if (active == null || !waiting.contains(active) || revoked)
            {
                return;
            }
            if (owner == null)
            {
                owner = active;
                waiting.remove(active);
                granted = owner;
            }
            else
            {
                revoked = true;
                giving = owner;
            }
        }
        if (granted != null)
        {
            granted.granted();
        }
        else
        {
            giving.revoked();
        }
    }

    private void cancelTimer()
    {
        if (timer != null)
        {
            timer.cancel();
            timer = null;
        }
    }

    /** A session that may run an engine. */
    interface Client
    {
        /** The engine may be started. Called on any thread. */
        void granted();

        /** The engine has to be stopped and given back by {@link EngineSlot#release}. Called on any thread. */
        void revoked();
    }
}
