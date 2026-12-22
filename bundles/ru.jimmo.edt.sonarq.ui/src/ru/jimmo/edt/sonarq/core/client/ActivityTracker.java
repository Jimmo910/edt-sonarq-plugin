/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/**
 * Records when a response last made progress: its headers arrived, or a chunk of its body did. This is what
 * tells a slow but healthy download from a stalled one.
 */
final class ActivityTracker
{
    private volatile long lastActivityNanos = System.nanoTime();

    /**
     * Returns how long nothing has arrived, counting from the creation of the tracker at first.
     *
     * @return the idle time in nanoseconds
     */
    long idleNanos()
    {
        return System.nanoTime() - lastActivityNanos;
    }

    private void touch()
    {
        lastActivityNanos = System.nanoTime();
    }

    /**
     * Wraps a body handler so that this tracker sees the headers and every chunk of the body.
     *
     * @param <T> the body type
     * @param handler the handler that reads the body, not {@code null}
     * @return the tracking handler, never {@code null}
     */
    <T> HttpResponse.BodyHandler<T> track(HttpResponse.BodyHandler<T> handler)
    {
        return info ->
        {
            touch();
            return new TrackingSubscriber<>(handler.apply(info));
        };
    }

    private final class TrackingSubscriber<T> implements HttpResponse.BodySubscriber<T>
    {
        private final HttpResponse.BodySubscriber<T> delegate;

        TrackingSubscriber(HttpResponse.BodySubscriber<T> delegate)
        {
            this.delegate = delegate;
        }

        @Override
        public CompletionStage<T> getBody()
        {
            return delegate.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription)
        {
            delegate.onSubscribe(subscription);
        }

        @Override
        public void onNext(List<ByteBuffer> chunk)
        {
            touch();
            delegate.onNext(chunk);
        }

        @Override
        public void onError(Throwable failure)
        {
            delegate.onError(failure);
        }

        @Override
        public void onComplete()
        {
            delegate.onComplete();
        }
    }
}
