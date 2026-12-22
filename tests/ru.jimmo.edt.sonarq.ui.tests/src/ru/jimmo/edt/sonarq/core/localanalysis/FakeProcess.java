/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** A process that does not exist in the system and ends when the test says so. */
final class FakeProcess extends Process
{
    private final CompletableFuture<Process> exit = new CompletableFuture<>();

    /** Lets the process end. */
    void end()
    {
        exit.complete(this);
    }

    @Override
    public CompletableFuture<Process> onExit()
    {
        return exit;
    }

    @Override
    public boolean isAlive()
    {
        return !exit.isDone();
    }

    @Override
    public int waitFor()
    {
        exit.join();
        return 0;
    }

    @Override
    public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException
    {
        try
        {
            exit.get(timeout, unit);
            return true;
        }
        catch (TimeoutException e)
        {
            return false;
        }
        catch (ExecutionException e)
        {
            throw new AssertionError(e);
        }
    }

    @Override
    public int exitValue()
    {
        if (isAlive())
        {
            throw new IllegalThreadStateException();
        }
        return 0;
    }

    @Override
    public void destroy()
    {
        throw new AssertionError("Nobody may end it");
    }

    @Override
    public OutputStream getOutputStream()
    {
        return OutputStream.nullOutputStream();
    }

    @Override
    public InputStream getInputStream()
    {
        return InputStream.nullInputStream();
    }

    @Override
    public InputStream getErrorStream()
    {
        return InputStream.nullInputStream();
    }
}
