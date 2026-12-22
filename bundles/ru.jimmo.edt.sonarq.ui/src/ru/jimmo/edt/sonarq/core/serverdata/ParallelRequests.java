/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation.ServerWork;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;

/** Sends a list of requests, a few at a time. */
final class ParallelRequests
{
    /** How many requests run at the same time. */
    static final int LIMIT = 3;

    private ParallelRequests()
    {
    }

    /**
     * The answers.
     *
     * @param <T> the type of an answer
     * @param results the answers in the order of the requests, {@code null} for those not received
     * @param failure the first failure, after which no more requests were sent, or {@code null}
     */
    record Answers<T>(List<T> results, SonarServerException failure)
    {
    }

    private record Numbered<T>(int number, T answer)
    {
    }

    /**
     * Sends the requests and waits for the answers.
     *
     * @param <T> the type of an answer
     * @param requests the requests, not {@code null}
     * @param monitor stops the requests when cancelled, not {@code null}
     * @param onAnswer gets every answer in the calling thread in the order they arrive, not {@code null}
     * @return the answers, never {@code null}
     * @throws SonarServerException if the thread was interrupted
     * @throws OperationCanceledException if the monitor was cancelled
     */
    static <T> Answers<T> run(List<ServerWork<T>> requests, IProgressMonitor monitor, Consumer<T> onAnswer)
        throws SonarServerException
    {
        List<T> results = new ArrayList<>(Collections.nCopies(requests.size(), null));
        if (requests.isEmpty())
        {
            return new Answers<>(results, null);
        }
        ExecutorService threads =
            Executors.newFixedThreadPool(Math.min(LIMIT, requests.size()), Thread.ofVirtual().factory());
        try
        {
            CompletionService<Numbered<T>> running = new ExecutorCompletionService<>(threads);
            for (int i = 0; i < requests.size(); i++)
            {
                int number = i;
                running.submit(() -> new Numbered<>(number, send(requests.get(number), monitor)));
            }
            for (int i = 0; i < requests.size(); i++)
            {
                Numbered<T> next = running.take().get();
                results.set(next.number(), next.answer());
                onAnswer.accept(next.answer());
            }
            return new Answers<>(results, null);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            throw new SonarServerException(FailureKind.INTERRUPTED, "The loading was interrupted", e); //$NON-NLS-1$
        }
        catch (ExecutionException e)
        {
            if (e.getCause() instanceof SonarServerException failure)
            {
                Interruption.rethrow(failure);
                return new Answers<>(results, failure);
            }
            if (e.getCause() instanceof RuntimeException failure)
            {
                throw failure;
            }
            throw new IllegalStateException(e.getCause());
        }
        finally
        {
            threads.shutdownNow();
        }
    }

    private static <T> T send(ServerWork<T> request, IProgressMonitor monitor) throws SonarServerException
    {
        if (monitor.isCanceled())
        {
            throw new OperationCanceledException();
        }
        return RequestCancellation.callWith(monitor, request);
    }
}
