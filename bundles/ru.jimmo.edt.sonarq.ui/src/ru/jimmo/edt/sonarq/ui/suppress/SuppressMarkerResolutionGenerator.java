/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.suppress;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.eclipse.core.resources.IMarker;
import org.eclipse.osgi.util.NLS;
import org.eclipse.ui.IMarkerResolution;
import org.eclipse.ui.IMarkerResolutionGenerator2;

import ru.jimmo.edt.sonarq.core.suppress.BslSuppression;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.editors.EditorIssue;
import ru.jimmo.edt.sonarq.ui.editors.IssueActions;
import ru.jimmo.edt.sonarq.ui.markers.IssueMarkers;

/**
 * Contributes the Problems-view quick fixes to {@value IssueMarkers#MARKER_TYPE} markers
 * (issue #7), registered via {@code org.eclipse.ui.ide.markerResolution} in {@code plugin.xml}. Suppressing applies the
 * same {@link SuppressionApplier} edit the SonarQube Issues view's context-menu action uses.
 */
public class SuppressMarkerResolutionGenerator implements IMarkerResolutionGenerator2
{
    @Override
    public boolean hasResolutions(IMarker marker)
    {
        return EditorIssue.of(marker) != null;
    }

    @Override
    public IMarkerResolution[] getResolutions(IMarker marker)
    {
        EditorIssue issue = EditorIssue.of(marker);
        if (issue == null)
        {
            return new IMarkerResolution[0];
        }
        String rule = BslSuppression.bareRuleKey(issue.ruleKey());
        List<IMarkerResolution> resolutions = new ArrayList<>();
        if (hasRuleKeyAndLine(marker))
        {
            resolutions.add(new SuppressMarkerResolution(rule));
        }
        resolutions.add(new ActionResolution(NLS.bind(Messages.IssueAction_DescribeRule, rule),
            IssueActions::describeRule));
        resolutions.add(new ActionResolution(Messages.IssueAction_ShowInList, IssueActions::showInList));
        return resolutions.toArray(IMarkerResolution[]::new);
    }

    /**
     * Tells whether an issue can be suppressed: a marker only has a suppression quick fix when it
     * carries a non-empty {@link IssueMarkers#ATTR_RULE_KEY} and a positive {@link IMarker#LINE_NUMBER}.
     *
     * @param marker the marker to check, not {@code null}
     * @return {@code true} when both attributes are present and valid
     */
    static boolean hasRuleKeyAndLine(IMarker marker)
    {
        String ruleKey = marker.getAttribute(IssueMarkers.ATTR_RULE_KEY, ""); //$NON-NLS-1$
        int line = marker.getAttribute(IMarker.LINE_NUMBER, -1);
        return !ruleKey.isEmpty() && line > 0;
    }

    /**
     * A quick fix that does not change the source.
     *
     * @param label the label
     * @param action what to do with the issue
     */
    private record ActionResolution(String label, Consumer<EditorIssue> action) implements IMarkerResolution
    {
        @Override
        public String getLabel()
        {
            return label;
        }

        @Override
        public void run(IMarker marker)
        {
            EditorIssue issue = EditorIssue.of(marker);
            if (issue != null)
            {
                action.accept(issue);
            }
        }
    }
}
