/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.runtime.Adapters;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.source.IAnnotationModel;
import org.eclipse.ui.IViewPart;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.PlatformUI;

import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.suppress.BslSuppression;
import ru.jimmo.edt.sonarq.ui.issues.IssueList.Position;
import ru.jimmo.edt.sonarq.ui.settings.SonarConnectionFactory;
import ru.jimmo.edt.sonarq.ui.suppress.IssueSuppression;
import ru.jimmo.edt.sonarq.ui.views.IssuesView;

/** What the user can do with an issue from the editor and the Problems view. Must be used in the UI thread. */
public final class IssueActions
{
    private static final String RULE_PAGE = "/coding_rules?open=%1$s&rule_key=%1$s"; //$NON-NLS-1$

    private static final String ENGINE_PAGE =
        "https://1c-syntax.github.io/bsl-language-server/diagnostics/%s"; //$NON-NLS-1$

    private IssueActions()
    {
    }

    /**
     * Writes the comments that suppress an issue, or tells the user why this is not possible.
     *
     * @param issue the issue, not {@code null}
     */
    public static void suppress(EditorIssue issue)
    {
        if (issue.marker() != null)
        {
            IssueSuppression.suppress(issue.marker());
        }
        else if (issue.merged() != null && issue.file() != null)
        {
            suppressMerged(issue);
        }
    }

    /**
     * Opens the page of the rule in a browser: on the server, or for a rule without a repository in the
     * documentation of BSL Language Server.
     *
     * @param issue the issue, not {@code null}
     */
    public static void describeRule(EditorIssue issue)
    {
        boolean onServer = issue.file() == null || !EditorIssue.isWithoutServer(issue.file());
        openRule(onServer ? new SonarConnectionFactory().baseUrl() : Optional.empty(), issue.ruleKey());
    }

    /**
     * Opens the page of a rule in a browser.
     *
     * @param server the address of the server the rule comes from, empty for the documentation of the language server,
     *     not {@code null}
     * @param ruleKey the rule key, not {@code null}
     */
    public static void openRule(Optional<String> server, String ruleKey)
    {
        openPage(rulePage(server, ruleKey));
    }

    /**
     * Opens a page in a browser.
     *
     * @param page the address, not {@code null}
     */
    public static void openPage(String page)
    {
        try
        {
            PlatformUI.getWorkbench().getBrowserSupport().createBrowser(null).openURL(URI.create(page).toURL());
        }
        catch (PartInitException | MalformedURLException | IllegalArgumentException e)
        {
            Platform.getLog(IssueActions.class).error(e.getMessage(), e);
        }
    }

    /**
     * Opens the issues view and selects the issue there, if the view can do so.
     *
     * @param issue the issue, not {@code null}
     */
    public static void showInList(EditorIssue issue)
    {
        IWorkbenchWindow window = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
        IWorkbenchPage page = window != null ? window.getActivePage() : null;
        if (page == null)
        {
            return;
        }
        try
        {
            IViewPart view = page.showView(IssuesView.VIEW_ID);
            IssueRevealTarget target = Adapters.adapt(view, IssueRevealTarget.class);
            if (target != null && issue.file() != null)
            {
                target.reveal(issue.file(), issue.key());
            }
        }
        catch (PartInitException e)
        {
            Platform.getLog(IssueActions.class).error(e.getMessage(), e);
        }
    }

    /**
     * @param server the address of the server, if there is one, not {@code null}
     * @param ruleKey the rule key, not {@code null}
     * @return the address of the page of the rule, never {@code null}
     */
    static String rulePage(Optional<String> server, String ruleKey)
    {
        boolean onServer = server.isPresent() && ruleKey.indexOf(':') > 0;
        String key = onServer ? ruleKey : BslSuppression.bareRuleKey(ruleKey);
        return (onServer ? server.get() + RULE_PAGE : ENGINE_PAGE)
            .replace("%1$s", encode(key)).replace("%s", encode(key)); //$NON-NLS-1$ //$NON-NLS-2$
    }

    private static String encode(String value)
    {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static void suppressMerged(EditorIssue issue)
    {
        EditorDocument editor = OpenEditors.getInstance().find(issue.file());
        SonarAnnotation annotation = editor != null ? annotationOf(editor.model(), issue) : null;
        int line = issue.merged().issue().line();
        if (annotation != null)
        {
            try
            {
                // The annotation followed the edits made since the last snapshot.
                line = editor.document().getLineOfOffset(editor.model().getPosition(annotation).getOffset()) + 1;
            }
            catch (BadLocationException e)
            {
                Platform.getLog(IssueActions.class).warn(e.getMessage(), e);
            }
        }
        if (IssueSuppression.suppress(issue.file(), issue.merged(), line).inserted() && annotation != null)
        {
            editor.model().removeAnnotation(annotation);
        }
    }

    /**
     * Finds an issue in the editor of its module: its annotation followed the edits made since.
     *
     * @param file the file, not {@code null}
     * @param merged the issue, not {@code null}
     * @return the place, or {@code null} when the module is not open or the issue has no annotation
     */
    public static Position placeInEditor(IFile file, MergedIssue merged)
    {
        EditorDocument editor = OpenEditors.getInstance().find(file);
        SonarAnnotation annotation = editor != null ? annotationOf(editor.model(), EditorIssue.of(file, merged)) : null;
        return annotation != null ? editor.model().getPosition(annotation) : null;
    }

    private static SonarAnnotation annotationOf(IAnnotationModel model, EditorIssue issue)
    {
        for (var annotations = model.getAnnotationIterator(); annotations.hasNext();)
        {
            if (annotations.next() instanceof SonarAnnotation own && own.issue().id().equals(issue.merged().id())
                && model.getPosition(own) != null)
            {
                return own;
            }
        }
        return null;
    }
}
