/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.regex.Pattern;

import javax.net.ssl.SSLException;

import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.CeTask;
import ru.jimmo.edt.sonarq.core.model.ComponentInfo;
import ru.jimmo.edt.sonarq.core.model.IssueQuery;
import ru.jimmo.edt.sonarq.core.model.IssuesPage;

/**
 * {@link ISonarServerClient} implementation on top of {@link java.net.http.HttpClient}.
 * Instances are safe for concurrent use from multiple threads.
 *
 * <p>Each instance owns a {@link HttpClient}, which owns a selector thread and a connection pool, so
 * instances are meant to be shared and outlive a single request - see {@link SonarHttpClients}, which keeps
 * one per connection configuration - and released through {@link #close()} rather than left to the garbage
 * collector.
 *
 * <p>The connection timeout limits how long the server may stay silent: before the response headers, and
 * then between two chunks of the body. A large answer over a slow link may therefore take longer than the
 * timeout. One API call as a whole - with its authentication fallback and retries - is limited to
 * {@value #CALL_LIMIT_FACTOR} timeouts, so a server that trickles cannot hold a job forever. A call is aborted
 * earlier when the monitor bound by {@link RequestCancellation} is cancelled or the thread is interrupted.
 */
public final class SonarHttpClient implements ISonarServerClient, AutoCloseable
{
    private static final int PAGE_SIZE = 500;

    /** How often a waiting call looks at its monitor. */
    private static final long POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(100);

    /** The longest one API call may take, in connection timeouts. */
    private static final int CALL_LIMIT_FACTOR = 10;

    private static final int MAX_RETRIES = 2;

    private static final long DEFAULT_RETRY_DELAY_MILLIS = 500;

    /** A server that asks to come back later than this gets no retry: the user learns about it instead. */
    private static final long MAX_RETRY_DELAY_MILLIS = 5_000;

    private static final Set<Integer> RETRYABLE_STATUSES = Set.of(429, 502, 503, 504);

    private static final Pattern VERSION = Pattern.compile("\\d+(\\.\\d+)+[\\w.\\-]*"); //$NON-NLS-1$

    private final SonarConnection connection;
    private final HttpClient http;
    private final Duration callLimit;
    private volatile boolean useBasicAuth;
    private volatile boolean closed;

    /**
     * Creates a client for the given connection.
     *
     * @param connection the connection settings, not {@code null}
     */
    public SonarHttpClient(SonarConnection connection)
    {
        this(connection, Duration.ofSeconds(connection.timeoutSeconds()).multipliedBy(CALL_LIMIT_FACTOR));
    }

    /**
     * Creates a client with an explicit limit for a whole API call; lets the tests keep it short.
     *
     * @param connection the connection settings, not {@code null}
     * @param callLimit the longest one API call may take, not {@code null}
     */
    SonarHttpClient(SonarConnection connection, Duration callLimit)
    {
        this.connection = connection;
        this.http = newHttpClient(connection);
        this.callLimit = callLimit;
    }

    /**
     * Builds the underlying {@link HttpClient} for a connection.
     *
     * <p>Normal redirects are followed ({@link HttpClient.Redirect#NORMAL}): a SonarQube instance published
     * behind an {@code http} to {@code https} redirect - or at a URL the server itself normalizes, e.g. a
     * context path with or without its trailing element - answers the first request with a 3xx whose body is
     * an HTML redirect page, not JSON. With the JDK default ({@link HttpClient.Redirect#NEVER}) that body
     * reached {@link SonarJsonParser} and the user was shown a Gson syntax error instead of the issues, with
     * nothing pointing at the URL as the cause. {@code NORMAL} rather than {@code ALWAYS} deliberately: it
     * refuses to downgrade an {@code https} URL to plain {@code http}, so a redirect can never silently move
     * the request - and its {@code Authorization: Bearer <token>} header - onto an unencrypted connection.
     *
     * <p>Package-private so the headless test fragment can assert the policy without reaching into the
     * instance field.
     *
     * @param connection the connection settings, not {@code null}
     * @return the configured client, never {@code null}
     */
    static HttpClient newHttpClient(SonarConnection connection)
    {
        return HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(connection.timeoutSeconds()))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    }

    /**
     * Releases the underlying {@link HttpClient} and its selector thread.
     *
     * <p>Uses {@link HttpClient#shutdownNow()} rather than {@link HttpClient#close()}: {@code close()} blocks
     * until every in-flight exchange finishes, which would let a hung server stall whoever is disposing the
     * client (a preference page being closed, or the plug-in stopping). Idempotent; the instance must not be
     * used afterwards. Timeouts and job cancellation are unaffected - this is a teardown call,
     * never made while the client is still an active refresh's client (see {@link SonarHttpClients}).
     */
    @Override
    public void close()
    {
        closed = true;
        http.shutdownNow();
    }

    /**
     * Tells whether {@link #close()} has been called on this client.
     *
     * @return {@code true} once the client has been closed
     */
    public boolean isClosed()
    {
        return closed;
    }

    @Override
    public String serverVersion() throws SonarServerException
    {
        String path = "/api/server/version"; //$NON-NLS-1$
        HttpResponse<String> response = get(path);
        String version = response.body().trim();
        if (!VERSION.matcher(version).matches())
        {
            throw notSonarQube(path, response, null);
        }
        return version;
    }

    /**
     * Asks the server whether it accepts the token of this connection.
     *
     * <p>{@code /api/authentication/validate} always answers 200 with {@code {"valid": true|false}}. For a
     * request without credentials {@code valid} does not describe any token: it is {@code true} when the
     * server allows anonymous access and {@code false} when it forces authentication. No credentials are sent
     * when the token is empty, so the caller has to read the result that way.
     *
     * <p>Makes up to two API calls, each with its own limit.
     *
     * @return {@code true} if the token - or, for an empty token, anonymous access - is accepted
     * @throws SonarServerException if the call fails, or a redirect to another server dropped the token
     */
    public boolean validateToken() throws SonarServerException
    {
        String path = "/api/authentication/validate"; //$NON-NLS-1$
        HttpResponse<String> response = get(path);
        if (!connection.token().isEmpty() && leftOrigin(requestUri(path), response.uri()))
        {
            // The answer is about an anonymous session: the token never reached the final server.
            throw redirected(path, response);
        }
        boolean valid = parse(path, response, SonarJsonParser::parseTokenValid);
        if (!valid && !connection.token().isEmpty() && !useBasicAuth)
        {
            // A server that knows only Basic reports a good Bearer token as invalid here, with 200 and not
            // the 401 the fallback in get() reacts to.
            HttpResponse<String> basic = sendWithRetries(requestUri(path), true, newDeadline());
            valid = basic.statusCode() == 200 && parse(path, basic, SonarJsonParser::parseTokenValid);
        }
        return valid;
    }

    @Override
    public String serverEdition() throws SonarServerException
    {
        try
        {
            return getJson("/api/navigation/global", SonarJsonParser::parseEdition); //$NON-NLS-1$
        }
        catch (SonarServerException e)
        {
            int code = e.getStatusCode();
            if (code == 401 || code == 403 || code == 404)
            {
                return ""; //$NON-NLS-1$
            }
            throw e;
        }
    }

    @Override
    public List<BranchInfo> listBranches(String projectKey) throws SonarServerException
    {
        try
        {
            return getJson("/api/project_branches/list?project=" + encode(projectKey), //$NON-NLS-1$
                SonarJsonParser::parseBranches);
        }
        catch (SonarServerException e)
        {
            if (e.getStatusCode() == 400 || e.getStatusCode() == 404)
            {
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public IssuesPage searchIssuesPage(IssueQuery query, int page) throws SonarServerException
    {
        StringBuilder url = new StringBuilder("/api/issues/search?resolved=false&ps=") //$NON-NLS-1$
            .append(PAGE_SIZE)
            .append("&p=").append(page) //$NON-NLS-1$
            .append("&componentKeys=").append(encode(query.projectKey())); //$NON-NLS-1$
        if (query.branch() != null && !query.branch().isEmpty())
        {
            url.append("&branch=").append(encode(query.branch())); //$NON-NLS-1$
        }
        return getJson(url.toString(), SonarJsonParser::parseIssuesPage);
    }

    @Override
    public List<ComponentInfo> searchProjects(String namePart) throws SonarServerException
    {
        return getJson("/api/components/search?qualifiers=TRK&q=" + encode(namePart), //$NON-NLS-1$
            SonarJsonParser::parseComponents);
    }

    @Override
    public Set<String> serverLanguages() throws SonarServerException
    {
        return getJson("/api/languages/list", SonarJsonParser::parseLanguages); //$NON-NLS-1$
    }

    @Override
    public CeTask ceTaskStatus(String taskId) throws SonarServerException
    {
        return getJson("/api/ce/task?id=" + encode(taskId), SonarJsonParser::parseCeTask); //$NON-NLS-1$
    }

    private <T> T getJson(String pathAndQuery, Function<String, T> parser) throws SonarServerException
    {
        return parse(pathAndQuery, get(pathAndQuery), parser);
    }

    private static <T> T parse(String pathAndQuery, HttpResponse<String> response, Function<String, T> parser)
        throws SonarServerException
    {
        try
        {
            return parser.apply(response.body());
        }
        catch (RuntimeException e)
        {
            // Not JSON (a login or proxy page), or JSON of some other shape: Gson has a different unchecked
            // exception for each case.
            throw notSonarQube(pathAndQuery, response, e);
        }
    }

    private HttpResponse<String> get(String pathAndQuery) throws SonarServerException
    {
        URI uri = requestUri(pathAndQuery);
        long deadline = newDeadline();
        boolean usedBasic = useBasicAuth;
        HttpResponse<String> response = sendWithRetries(uri, usedBasic, deadline);
        if (response.statusCode() == 401 && !connection.token().isEmpty())
        {
            if (leftOrigin(uri, response.uri()))
            {
                throw redirected(pathAndQuery, response);
            }
            if (!usedBasic)
            {
                useBasicAuth = true;
                response = sendWithRetries(uri, true, deadline);
            }
        }
        if (response.statusCode() >= 400)
        {
            throw new SonarServerException(response.statusCode(),
                "HTTP " + response.statusCode() + " for " + pathAndQuery); //$NON-NLS-1$ //$NON-NLS-2$
        }
        return response;
    }

    private long newDeadline()
    {
        return System.nanoTime() + callLimit.toNanos();
    }

    private HttpResponse<String> sendWithRetries(URI uri, boolean basicAuth, long deadline)
        throws SonarServerException
    {
        for (int attempt = 0;; attempt++)
        {
            HttpResponse<String> response = send(uri, basicAuth, deadline);
            if (attempt == MAX_RETRIES || !RETRYABLE_STATUSES.contains(response.statusCode()))
            {
                return response;
            }
            long delay = retryDelayMillis(response.headers().firstValue("Retry-After"), attempt, //$NON-NLS-1$
                Instant.now());
            if (delay > MAX_RETRY_DELAY_MILLIS
                || TimeUnit.MILLISECONDS.toNanos(delay) >= deadline - System.nanoTime())
            {
                return response;
            }
            pause(delay);
        }
    }

    /**
     * Works out how long to wait before a retry.
     *
     * @param retryAfter the {@code Retry-After} header, a number of seconds or an HTTP date
     * @param attempt the zero-based number of the attempt that failed
     * @param now the current time, not {@code null}
     * @return the delay in milliseconds, never negative
     */
    static long retryDelayMillis(Optional<String> retryAfter, int attempt, Instant now)
    {
        long fallback = DEFAULT_RETRY_DELAY_MILLIS << attempt;
        if (retryAfter.isEmpty())
        {
            return fallback;
        }
        String value = retryAfter.get().trim();
        try
        {
            if (value.matches("\\d{1,9}")) //$NON-NLS-1$
            {
                return TimeUnit.SECONDS.toMillis(Long.parseLong(value));
            }
            Instant until = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            return Math.max(0, Duration.between(now, until).toMillis());
        }
        catch (DateTimeException e)
        {
            return fallback;
        }
    }

    private static void pause(long millis) throws SonarServerException
    {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        try
        {
            for (long left = end - System.nanoTime(); left > 0; left = end - System.nanoTime())
            {
                RequestCancellation.check();
                TimeUnit.NANOSECONDS.sleep(Math.min(left, POLL_NANOS));
            }
        }
        catch (InterruptedException e)
        {
            throw interrupted(e);
        }
    }

    /**
     * Sends one request and waits for the whole answer, as long as the server keeps sending it.
     *
     * <p>Asynchronously, because neither the request timeout of the JDK client, which ends with the response
     * headers, nor its blocking {@code send} can be told to stop when a body stalls or a monitor is cancelled.
     */
    private HttpResponse<String> send(URI uri, boolean basicAuth, long deadline) throws SonarServerException
    {
        HttpRequest request = newRequest(uri, basicAuth);
        RequestCancellation.check();
        long timeout = TimeUnit.SECONDS.toNanos(connection.timeoutSeconds());
        ActivityTracker activity = new ActivityTracker();
        CompletableFuture<HttpResponse<String>> future =
            http.sendAsync(request, activity.track(HttpResponse.BodyHandlers.ofString()));
        try
        {
            while (true)
            {
                RequestCancellation.check();
                long idleLeft = timeout - activity.idleNanos();
                if (idleLeft <= 0)
                {
                    throw new SonarServerException(FailureKind.TIMEOUT,
                        "Nothing received for " + connection.timeoutSeconds() //$NON-NLS-1$
                            + " s: " + uri, null); //$NON-NLS-1$
                }
                long callLeft = deadline - System.nanoTime();
                if (callLeft <= 0)
                {
                    throw new SonarServerException(FailureKind.TIMEOUT,
                        "No complete answer within " + callLimit.toSeconds() + " s: " + uri, //$NON-NLS-1$ //$NON-NLS-2$
                        null);
                }
                try
                {
                    return future.get(Math.min(POLL_NANOS, Math.min(idleLeft, callLeft)), TimeUnit.NANOSECONDS);
                }
                catch (TimeoutException e)
                {
                    // Only a poll interval has passed; the loop decides whether to go on waiting.
                }
            }
        }
        catch (InterruptedException e)
        {
            throw interrupted(e);
        }
        catch (ExecutionException e)
        {
            throw transportFailure(uri, e.getCause());
        }
        catch (CancellationException e)
        {
            throw transportFailure(uri, e);
        }
        finally
        {
            // Aborts the exchange and drops its connection; does nothing once the answer is complete.
            future.cancel(true);
        }
    }

    private URI requestUri(String pathAndQuery) throws SonarServerException
    {
        try
        {
            URI uri = URI.create(connection.baseUrl() + pathAndQuery);
            // The builder rejects a missing or unsupported scheme and a missing host.
            HttpRequest.newBuilder(uri);
            return uri;
        }
        catch (IllegalArgumentException e)
        {
            throw new SonarServerException(FailureKind.INVALID_URL, e.getMessage(), e);
        }
    }

    private HttpRequest newRequest(URI uri, boolean basicAuth) throws SonarServerException
    {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri).GET();
        if (!connection.token().isEmpty())
        {
            try
            {
                builder.header("Authorization", authHeader(basicAuth)); //$NON-NLS-1$
            }
            catch (IllegalArgumentException e)
            {
                // The JDK message quotes the header value, i.e. the token: neither it nor the cause may leak.
                throw new SonarServerException(FailureKind.INVALID_TOKEN,
                    "The token contains characters that are not allowed in an HTTP header", null); //$NON-NLS-1$
            }
        }
        return builder.build();
    }

    private static SonarServerException interrupted(InterruptedException e)
    {
        Thread.currentThread().interrupt();
        return new SonarServerException(FailureKind.INTERRUPTED, "The request was interrupted", e); //$NON-NLS-1$
    }

    private static SonarServerException transportFailure(URI uri, Throwable cause)
    {
        String detail = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
        return new SonarServerException(kindOf(cause), detail + ": " + uri, cause); //$NON-NLS-1$
    }

    /**
     * Classifies a transport failure by its whole cause chain.
     *
     * <p>An unresolvable host in particular surfaces as a {@link ConnectException} without a message, and
     * only its cause tells it from a refused connection.
     *
     * @param failure the failure, not {@code null}
     * @return the kind, {@link FailureKind#NETWORK} when nothing more specific is known
     */
    static FailureKind kindOf(Throwable failure)
    {
        if (hasCause(failure, HttpTimeoutException.class))
        {
            return FailureKind.TIMEOUT;
        }
        if (hasCause(failure, SSLException.class))
        {
            return FailureKind.TLS;
        }
        if (hasCause(failure, UnknownHostException.class) || hasCause(failure, UnresolvedAddressException.class))
        {
            return FailureKind.UNKNOWN_HOST;
        }
        if (hasCause(failure, ConnectException.class) || hasCause(failure, NoRouteToHostException.class))
        {
            return FailureKind.CONNECTION_REFUSED;
        }
        return FailureKind.NETWORK;
    }

    private static boolean hasCause(Throwable failure, Class<? extends Throwable> type)
    {
        for (Throwable current = failure; current != null; current = current.getCause())
        {
            if (type.isInstance(current))
            {
                return true;
            }
        }
        return false;
    }

    private static SonarServerException notSonarQube(String pathAndQuery, HttpResponse<String> response,
        RuntimeException cause)
    {
        return new SonarServerException(FailureKind.NOT_SONARQUBE,
            "Unexpected answer for " + pathAndQuery + ": HTTP " + response.statusCode() //$NON-NLS-1$ //$NON-NLS-2$
                + ", Content-Type " //$NON-NLS-1$
                + response.headers().firstValue("Content-Type").orElse("not specified"), //$NON-NLS-1$ //$NON-NLS-2$
            cause);
    }

    private static SonarServerException redirected(String pathAndQuery, HttpResponse<String> response)
    {
        String target = redirectBaseUrl(response.uri(), pathAndQuery);
        return SonarServerException.redirected(response.statusCode(), target,
            "HTTP " + response.statusCode() + " for " + pathAndQuery //$NON-NLS-1$ //$NON-NLS-2$
                + " after a redirect to " + target); //$NON-NLS-1$
    }

    /**
     * Tells whether a redirect led to another server. The JDK client does not take the
     * {@code Authorization} header there, and this client does not send the token after it either.
     *
     * @param requested the requested address, not {@code null}
     * @param answered the address that answered, not {@code null}
     * @return {@code true} if the scheme, the host or the port differs
     */
    static boolean leftOrigin(URI requested, URI answered)
    {
        return !requested.getScheme().equalsIgnoreCase(answered.getScheme())
            || !requested.getHost().equalsIgnoreCase(answered.getHost())
            || portOf(requested) != portOf(answered);
    }

    private static int portOf(URI uri)
    {
        if (uri.getPort() >= 0)
        {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80; //$NON-NLS-1$
    }

    /**
     * Derives the server URL to configure from the address a redirect ended at.
     *
     * @param answered the address that answered, not {@code null}
     * @param pathAndQuery the API path that was requested, not {@code null}
     * @return the origin, with the context path when the redirect kept the API path
     */
    static String redirectBaseUrl(URI answered, String pathAndQuery)
    {
        int queryStart = pathAndQuery.indexOf('?');
        String apiPath = queryStart < 0 ? pathAndQuery : pathAndQuery.substring(0, queryStart);
        String path = answered.getRawPath();
        String context = path != null && path.endsWith(apiPath)
            ? path.substring(0, path.length() - apiPath.length()) : ""; //$NON-NLS-1$
        String port = answered.getPort() < 0 ? "" : ":" + answered.getPort(); //$NON-NLS-1$ //$NON-NLS-2$
        return answered.getScheme() + "://" + answered.getHost() + port + context; //$NON-NLS-1$
    }

    private String authHeader(boolean basicAuth)
    {
        if (basicAuth)
        {
            String credentials = connection.token() + ":"; //$NON-NLS-1$
            return "Basic " //$NON-NLS-1$
                + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        }
        return "Bearer " + connection.token(); //$NON-NLS-1$
    }

    private static String encode(String value)
    {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
