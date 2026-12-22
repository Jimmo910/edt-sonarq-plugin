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
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.emf.common.util.URI;

import com._1c.g5.v8.derived.IDerivedDataManager;
import com._1c.g5.v8.dt.core.platform.IDerivedDataManagerProvider;
import com._1c.g5.v8.dt.validation.marker.IExtraInfoMap;
import com._1c.g5.v8.dt.validation.marker.IMarkerUpdateListener;
import com._1c.g5.v8.dt.validation.marker.Marker;
import com._1c.g5.v8.dt.validation.marker.MarkerFilter;
import com._1c.g5.v8.dt.validation.marker.MarkerIndex;
import com._1c.g5.v8.dt.validation.marker.MarkerSeverity;
import com._1c.g5.v8.dt.validation.marker.MarkerUpdateBatch;
import com._1c.g5.v8.dt.validation.marker.PlainEObjectMarker;
import com._1c.g5.v8.dt.validation.marker.StandardExtraInfo;
import com._1c.g5.v8.dt.validation.marker.v2.IMarkerManagerV2;
import com._1c.g5.wiring.ServiceAccess;

/**
 * The store of EDT. The only class that uses the classes of EDT, whose packages are imported optionally: only
 * {@link SafeStore} may create it, because everything here can fail with a {@link LinkageError}.
 *
 * <p>The markers of this plug-in carry their own check id, {@link #MARK}. EDT gives its checks ids of another form and
 * leaves the id of its own errors empty. All that is read, replaced and removed here is selected by this id, so the
 * markers of EDT stay as they are. The other direction does not hold: EDT replaces all markers of a module after it has
 * checked it.
 */
final class MarkerStore implements EdtProblemStore
{
    /**
     * The check id of the markers. The view shows it as it is. It must not be "SU" with a number, the form of the ids
     * EDT gives to checks.
     */
    static final String MARK = "SonarQube"; //$NON-NLS-1$

    /** The source type of the markers of modules. The view refuses a type it has no handler for. */
    private static final String SOURCE_TYPE = "BslEditor"; //$NON-NLS-1$

    /** The fragment of the module in the URI of its file. */
    private static final String MODULE = "/0"; //$NON-NLS-1$

    private final Map<Consumer<IProject>, IMarkerUpdateListener> listeners = new ConcurrentHashMap<>();

    /**
     * Checks that EDT has the methods used here, so that an incompatible version is noticed before anything is written.
     */
    MarkerStore()
    {
        require(IMarkerManagerV2.class, "setMarkers", IProject.class, MarkerUpdateBatch.class); //$NON-NLS-1$
        require(IMarkerManagerV2.class, "removeMarkersByCheckId", IProject.class, String.class); //$NON-NLS-1$
        require(IMarkerManagerV2.class, "addListener", IMarkerUpdateListener.class); //$NON-NLS-1$
        require(MarkerUpdateBatch.class, "addNewMarkers", Object.class, Object.class, String.class, //$NON-NLS-1$
            Marker[].class);
        require(IDerivedDataManagerProvider.class, "get", IProject.class); //$NON-NLS-1$
        require(IDerivedDataManager.class, "isAllComputed"); //$NON-NLS-1$
        require(ServiceAccess.class, "get", Class.class); //$NON-NLS-1$
    }

    private static void require(Class<?> type, String method, Class<?>... parameters)
    {
        try
        {
            type.getMethod(method, parameters);
        }
        catch (NoSuchMethodException e)
        {
            throw (LinkageError)new NoSuchMethodError(e.getMessage()).initCause(e);
        }
    }

    @Override
    public State state(IProject project)
    {
        IDerivedDataManager computations = ServiceAccess.get(IDerivedDataManagerProvider.class).get(project);
        if (computations == null)
        {
            return State.CLOSED;
        }
        return computations.isAllComputed() && !isRunning(ResourcesPlugin.FAMILY_AUTO_BUILD)
            && !isRunning(ResourcesPlugin.FAMILY_MANUAL_BUILD) ? State.READY : State.BUSY;
    }

    private static boolean isRunning(Object family)
    {
        for (Job job : Job.getJobManager().find(family))
        {
            if (job.getState() == Job.RUNNING)
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads past the filters of the view: a hidden marker is not a lost one. Sees what EDT has committed. Never commit
     * here: that acts on the changes of EDT too, and a failure rolls them back.
     */
    @Override
    public Map<String, List<EdtProblem>> read(IProject project)
    {
        IMarkerManagerV2 manager = manager();
        Map<String, List<EdtProblem>> problems = new HashMap<>();
        MarkerFilter own = MarkerFilter.createProjectFilter(project).addValue(MarkerIndex.CHECK_ID, MARK);
        try (Stream<Marker> markers = manager.createReader(List.of(project), true).markers(own))
        {
            markers.forEach(marker ->
            {
                if (marker instanceof PlainEObjectMarker module)
                {
                    problems.computeIfAbsent(pathOf(project, module), path -> new ArrayList<>())
                        .add(problemOf(module));
                }
            });
        }
        problems.values().forEach(list -> list.sort(ProblemList.ORDER));
        return problems;
    }

    @Override
    public void write(IProject project, Map<String, List<EdtProblem>> problems)
    {
        manager().setMarkers(project, batchOf(project, problems));
    }

    /**
     * Builds the change of the markers of some modules. For each of them the store removes the markers with both the id
     * of the module and {@link #MARK}, then adds the new ones.
     */
    static MarkerUpdateBatch batchOf(IProject project, Map<String, List<EdtProblem>> problems)
    {
        MarkerUpdateBatch batch = new MarkerUpdateBatch(problems.size());
        problems.forEach((path, list) ->
        {
            URI uri = uriOf(project, path);
            Marker[] markers = list.stream().map(problem -> markerOf(uri, problem)).toArray(Marker[]::new);
            batch.addNewMarkers(null, uri.toPlatformString(true), MARK, markers);
        });
        return batch;
    }

    @Override
    public void removeAll(IProject project)
    {
        manager().removeMarkersByCheckId(project, MARK);
    }

    @Override
    public void addListener(Consumer<IProject> listener)
    {
        IMarkerUpdateListener adapter = event -> event.getChangedProjects().forEach(listener);
        listeners.put(listener, adapter);
        manager().addListener(adapter);
    }

    @Override
    public void removeListener(Consumer<IProject> listener)
    {
        IMarkerUpdateListener adapter = listeners.get(listener);
        if (adapter != null)
        {
            manager().removeListener(adapter);
            listeners.remove(listener);
        }
    }

    private static IMarkerManagerV2 manager()
    {
        return ServiceAccess.get(IMarkerManagerV2.class);
    }

    private static URI uriOf(IProject project, String path)
    {
        return URI.createPlatformResourceURI(project.getFullPath().append(path).toString(), true);
    }

    private static String pathOf(IProject project, PlainEObjectMarker marker)
    {
        return marker.getMarkerId().substring(project.getFullPath().toString().length() + 1);
    }

    static Marker markerOf(URI uri, EdtProblem problem)
    {
        PlainEObjectMarker marker = new PlainEObjectMarker();
        marker.setSourceType(SOURCE_TYPE);
        marker.setCheckId(MARK);
        marker.setUri(uri);
        marker.setMessage(problem.message());
        marker.setSeverity(severityOf(problem.level()));
        marker.setCreatedAt(System.currentTimeMillis());
        IExtraInfoMap info = marker.getExtraInfo();
        info.put(StandardExtraInfo.TEXT_LINE, Integer.valueOf(problem.line()));
        info.put(StandardExtraInfo.TEXT_OFFSET, Integer.valueOf(problem.offset()));
        info.put(StandardExtraInfo.TEXT_LENGTH, Integer.valueOf(problem.length()));
        // A double click needs it.
        info.put(StandardExtraInfo.TEXT_URI_TO_PROBLEM, uri.appendFragment(MODULE).toString());
        return marker;
    }

    static EdtProblem problemOf(Marker marker)
    {
        IExtraInfoMap info = marker.getExtraInfo();
        return new EdtProblem(info.getIntOrDefault(StandardExtraInfo.TEXT_LINE, 0),
            info.getIntOrDefault(StandardExtraInfo.TEXT_OFFSET, 0),
            info.getIntOrDefault(StandardExtraInfo.TEXT_LENGTH, 0), levelOf(marker.getSeverity()),
            marker.getMessage());
    }

    private static MarkerSeverity severityOf(EdtProblem.Level level)
    {
        return switch (level)
        {
            case CRITICAL -> MarkerSeverity.CRITICAL;
            case MAJOR -> MarkerSeverity.MAJOR;
            case MINOR -> MarkerSeverity.MINOR;
            case TRIVIAL -> MarkerSeverity.TRIVIAL;
        };
    }

    private static EdtProblem.Level levelOf(MarkerSeverity severity)
    {
        return switch (severity)
        {
            case CRITICAL -> EdtProblem.Level.CRITICAL;
            case MAJOR -> EdtProblem.Level.MAJOR;
            case MINOR -> EdtProblem.Level.MINOR;
            default -> EdtProblem.Level.TRIVIAL;
        };
    }
}
