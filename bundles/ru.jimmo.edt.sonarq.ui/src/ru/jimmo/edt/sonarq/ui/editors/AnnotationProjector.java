/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.IEclipsePreferences.IPreferenceChangeListener;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentExtension4;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.AnnotationModelEvent;
import org.eclipse.jface.text.source.IAnnotationModel;
import org.eclipse.jface.text.source.IAnnotationModelExtension;
import org.eclipse.jface.text.source.IAnnotationModelListener;
import org.eclipse.jface.text.source.IAnnotationModelListenerExtension;
import org.eclipse.swt.widgets.Display;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesListener;
import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.markers.MarkerProjector;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;

/**
 * Shows the issues of one project in its open editors while the markers cannot: before they are written and while
 * a module has unsaved changes.
 *
 * <p>An editor shows either the markers of its file or the issues themselves, never both. Every change of an editor
 * is one update of its annotation model, so nothing flickers when the markers take over after a save. Annotations
 * move along with edits by themselves; new issues are taken only if they belong to exactly the edited text.
 *
 * <p>{@link #opened}, {@link #closed}, {@link #dirtyChanged} and {@link #dispose} must be called in the UI thread,
 * the other methods may be called from any thread. The UI thread only copies the text and changes annotations.
 */
public final class AnnotationProjector implements ProjectIssuesListener, OpenEditors.Listener
{
    private final IProject project;

    private final BiPredicate<String, FileIssues> markersWritten;

    private final BooleanSupplier wanted;

    private final Executor background;

    private final Executor ui;

    private final Runnable disconnect;

    /** The open files by annotation model. Used in the UI thread only. */
    private final Map<IAnnotationModel, OpenFile> files = new IdentityHashMap<>();

    private volatile ProjectIssuesSnapshot snapshot;

    /** Used in the UI thread only. */
    private boolean disposed;

    /**
     * Creates a projector for the editors of the workbench. Must be called in the UI thread.
     *
     * @param project the project, not {@code null}
     * @param markers writes the markers of the same project, not {@code null}
     * @param editors the open editors, not {@code null}
     * @param background runs the computations, must not be the UI thread, not {@code null}
     * @return the projector, already following the editors, never {@code null}
     */
    public static AnnotationProjector connect(IProject project, MarkerProjector markers, OpenEditors editors,
        Executor background)
    {
        Display display = Display.getCurrent();
        AnnotationProjector[] self = new AnnotationProjector[1];
        Consumer<Set<String>> listener = paths -> self[0].refresh(paths);
        IEclipsePreferences preferences = InstanceScope.INSTANCE.getNode(SonarqPlugin.PLUGIN_ID);
        IPreferenceChangeListener preferenceListener = event ->
        {
            if (PreferenceConstants.PREF_SHOW_IN_EDITOR.equals(event.getKey()))
            {
                self[0].refreshAll();
            }
        };
        BooleanSupplier wanted = () -> Platform.getPreferencesService().getBoolean(SonarqPlugin.PLUGIN_ID,
            PreferenceConstants.PREF_SHOW_IN_EDITOR, true, null);
        AnnotationProjector projector = new AnnotationProjector(project, markers::isWritten, wanted, background, task ->
        {
            if (!display.isDisposed())
            {
                display.asyncExec(task);
            }
        }, () ->
        {
            markers.removeListener(listener);
            editors.removeListener(self[0]);
            preferences.removePreferenceChangeListener(preferenceListener);
        });
        self[0] = projector;
        preferences.addPreferenceChangeListener(preferenceListener);
        markers.addListener(listener);
        editors.addListener(projector);
        return projector;
    }

    /**
     * @param project the project, not {@code null}
     * @param markersWritten tells whether the markers of a file show the given issues, which may be {@code null},
     *     not {@code null}
     * @param wanted whether the editors show the issues at all, not {@code null}
     * @param background runs the computations, not {@code null}
     * @param ui runs tasks in the UI thread, not {@code null}
     * @param disconnect removes this projector from what it listens to, not {@code null}
     */
    AnnotationProjector(IProject project, BiPredicate<String, FileIssues> markersWritten, BooleanSupplier wanted,
        Executor background, Executor ui, Runnable disconnect)
    {
        this.project = Objects.requireNonNull(project);
        this.markersWritten = markersWritten;
        this.wanted = wanted;
        this.background = background;
        this.ui = ui;
        this.disconnect = disconnect;
    }

    @Override
    public void issuesChanged(ProjectIssuesSnapshot newSnapshot, Set<String> changedPaths)
    {
        boolean first = snapshot == null;
        snapshot = newSnapshot;
        if (first)
        {
            refreshAll();
        }
        else
        {
            refresh(changedPaths);
        }
    }

    /** Checks all open editors, for example because the settings were changed. */
    void refreshAll()
    {
        ui.execute(() -> List.copyOf(files.values()).forEach(this::update));
    }

    /**
     * Checks the open editors of some files, for example because their markers were written.
     *
     * @param paths the project-relative paths, not {@code null}
     */
    public void refresh(Set<String> paths)
    {
        if (paths.isEmpty())
        {
            return;
        }
        ui.execute(() -> List.copyOf(files.values()).stream().filter(file -> paths.contains(file.path))
            .forEach(this::update));
    }

    @Override
    public void opened(EditorDocument editor)
    {
        if (disposed || !project.equals(editor.file().getProject()))
        {
            return;
        }
        OpenFile file = files.computeIfAbsent(editor.model(), model -> new OpenFile(editor));
        file.editors.add(editor);
        update(file);
    }

    @Override
    public void closed(EditorDocument editor)
    {
        OpenFile file = files.get(editor.model());
        if (file == null || !file.editors.remove(editor))
        {
            return;
        }
        if (!file.editors.isEmpty())
        {
            if (file.editor == editor)
            {
                file.editor = file.editors.iterator().next();
            }
            return;
        }
        files.remove(editor.model());
        file.model.removeAnnotationModelListener(file);
        // The model may live on in an editor nobody told about.
        showMarkers(file);
    }

    @Override
    public void dirtyChanged(EditorDocument editor)
    {
        OpenFile file = files.get(editor.model());
        if (file != null)
        {
            update(file);
        }
    }

    /** Gives all editors back to the markers and stops following them. */
    public void dispose()
    {
        if (disposed)
        {
            return;
        }
        disposed = true;
        disconnect.run();
        for (OpenFile file : files.values())
        {
            file.model.removeAnnotationModelListener(file);
            showMarkers(file);
        }
        files.clear();
    }

    /** Takes the text in the UI thread, computes in the background and applies the result in the UI thread. */
    private void update(OpenFile file)
    {
        if (snapshot == null || files.get(file.model) != file)
        {
            return;
        }
        if (file.computing)
        {
            file.outdated = true;
            return;
        }
        file.computing = true;
        file.outdated = false;
        String text = file.document.get();
        long stamp = stampOf(file.document);
        boolean dirty = file.isDirty();
        background.execute(() ->
        {
            AnnotationPlan plan = null;
            try
            {
                FileIssues issues = snapshot.files().get(file.path);
                plan = wanted.getAsBoolean()
                    ? AnnotationPlan.of(text, dirty, issues, markersWritten.test(file.path, issues))
                    : AnnotationPlan.nothing();
            }
            finally
            {
                AnnotationPlan computed = plan;
                ui.execute(() -> finish(file, computed, stamp, dirty));
            }
        });
    }

    private void finish(OpenFile file, AnnotationPlan plan, long stamp, boolean dirty)
    {
        file.computing = false;
        if (files.get(file.model) != file)
        {
            return;
        }
        if (file.outdated || stampOf(file.document) != stamp || file.isDirty() != dirty)
        {
            update(file);
            return;
        }
        if (plan == null)
        {
            return;
        }
        switch (plan.source())
        {
            case MARKERS -> showMarkers(file);
            case ISSUES -> showIssues(file, plan.issues());
            case UNCHANGED -> hideNewMarkers(file);
        }
    }

    /** Keeps the issues shown now, which move along with the text, free of markers written meanwhile. */
    private static void hideNewMarkers(OpenFile file)
    {
        if (file.showsIssues)
        {
            replace(file.model, annotationsOf(file.model).stream().filter(file.editor::isMarker).toList(), Map.of());
        }
    }

    private static void showMarkers(OpenFile file)
    {
        if (!file.showsIssues)
        {
            return;
        }
        file.showsIssues = false;
        List<Annotation> removed = new ArrayList<>();
        for (Annotation annotation : annotationsOf(file.model))
        {
            if (annotation instanceof SonarAnnotation || file.editor.isMarker(annotation))
            {
                removed.add(annotation);
            }
        }
        replace(file.model, removed, file.editor.createMarkerAnnotations());
    }

    private static void showIssues(OpenFile file, List<AnnotationPlan.Place> places)
    {
        file.showsIssues = true;
        Map<Object, List<SonarAnnotation>> present = new HashMap<>();
        List<Annotation> removed = new ArrayList<>();
        for (Annotation annotation : annotationsOf(file.model))
        {
            if (annotation instanceof SonarAnnotation own)
            {
                present.computeIfAbsent(own.issue().id(), id -> new ArrayList<>()).add(own);
            }
            else if (file.editor.isMarker(annotation))
            {
                removed.add(annotation);
            }
        }
        Map<Annotation, Position> added = new HashMap<>();
        for (AnnotationPlan.Place place : places)
        {
            SonarAnnotation same = takeSame(file.model, present.get(place.issue().id()), place);
            if (same != null)
            {
                same.update(place.issue());
            }
            else
            {
                added.put(new SonarAnnotation(file.editor.file(), place.issue()),
                    new Position(place.offset(), place.length()));
            }
        }
        present.values().forEach(removed::addAll);
        replace(file.model, removed, added);
    }

    /** Takes the annotation that shows the issue at its place already out of the list. */
    private static SonarAnnotation takeSame(IAnnotationModel model, List<SonarAnnotation> candidates,
        AnnotationPlan.Place place)
    {
        if (candidates == null)
        {
            return null;
        }
        for (Iterator<SonarAnnotation> iterator = candidates.iterator(); iterator.hasNext();)
        {
            SonarAnnotation candidate = iterator.next();
            Position position = model.getPosition(candidate);
            if (position != null && position.getOffset() == place.offset() && position.getLength() == place.length()
                && candidate.canShow(place.issue()))
            {
                iterator.remove();
                return candidate;
            }
        }
        return null;
    }

    private static void replace(IAnnotationModel model, List<Annotation> removed, Map<Annotation, Position> added)
    {
        if (removed.isEmpty() && added.isEmpty())
        {
            return;
        }
        if (model instanceof IAnnotationModelExtension extension)
        {
            extension.replaceAnnotations(removed.toArray(Annotation[]::new), added);
            return;
        }
        removed.forEach(model::removeAnnotation);
        added.forEach(model::addAnnotation);
    }

    private static List<Annotation> annotationsOf(IAnnotationModel model)
    {
        List<Annotation> annotations = new ArrayList<>();
        model.getAnnotationIterator().forEachRemaining(annotations::add);
        return annotations;
    }

    private static long stampOf(IDocument document)
    {
        return document instanceof IDocumentExtension4 extension ? extension.getModificationStamp()
            : IDocumentExtension4.UNKNOWN_MODIFICATION_STAMP;
    }

    /** One open file with all its editors. Fields are used in the UI thread only, unless noted otherwise. */
    private final class OpenFile implements IAnnotationModelListener, IAnnotationModelListenerExtension
    {
        private final String path;

        private final IDocument document;

        private final IAnnotationModel model;

        /**
         * One of the open editors; all of them have the same document, model and markers. Read from any thread. A
         * closed editor is replaced, so that nothing holds it.
         */
        private volatile EditorDocument editor;

        private final Set<EditorDocument> editors = new HashSet<>();

        private boolean computing;

        /** Whether something changed since the running computation started. */
        private boolean outdated;

        /** Whether issues are shown instead of the markers. Read from any thread. */
        private volatile boolean showsIssues;

        OpenFile(EditorDocument editor)
        {
            this.editor = editor;
            path = editor.file().getProjectRelativePath().toString();
            document = editor.document();
            model = editor.model();
            model.addAnnotationModelListener(this);
        }

        boolean isDirty()
        {
            return editors.stream().anyMatch(EditorDocument::isDirty);
        }

        @Override
        public void modelChanged(IAnnotationModel changed)
        {
            // Replaced by the method with the event.
        }

        /** Notices markers written while the issues are shown, so that nothing stays visible twice. */
        @Override
        public void modelChanged(AnnotationModelEvent event)
        {
            if (!showsIssues)
            {
                return;
            }
            for (Annotation annotation : event.getAddedAnnotations())
            {
                if (editor.isMarker(annotation))
                {
                    ui.execute(() -> update(this));
                    return;
                }
            }
        }
    }
}
