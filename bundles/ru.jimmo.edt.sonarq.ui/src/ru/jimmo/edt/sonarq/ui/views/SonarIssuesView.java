/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.jobs.IJobChangeEvent;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.jobs.JobChangeAdapter;
import org.eclipse.core.runtime.preferences.IPreferencesService;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.IMenuCreator;
import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.action.IToolBarManager;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.window.Window;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.ColumnViewerToolTipSupport;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.jface.viewers.TreeViewerColumn;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Link;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.TreeColumn;
import org.eclipse.ui.plugin.AbstractUIPlugin;
import org.eclipse.ui.part.ViewPart;

import ru.jimmo.edt.sonarq.core.analysis.AnalysisLaunchConfig;
import ru.jimmo.edt.sonarq.core.client.ISonarServerClient;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClients;
import ru.jimmo.edt.sonarq.core.localanalysis.LocalIssueProvider;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.core.provider.AnalysisTarget;
import ru.jimmo.edt.sonarq.core.provider.IIssueProvider;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.core.suppress.SuppressionLineShift;
import ru.jimmo.edt.sonarq.core.suppress.SuppressionOutcome;
import ru.jimmo.edt.sonarq.core.suppress.SuppressionResult;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.markers.MarkerStateVersion;
import ru.jimmo.edt.sonarq.ui.markers.MarkerSyncJob;
import ru.jimmo.edt.sonarq.ui.markers.MarkerSyncResult;
import ru.jimmo.edt.sonarq.ui.resources.AnchorMemory;
import ru.jimmo.edt.sonarq.ui.resources.IssueAnchors;
import ru.jimmo.edt.sonarq.ui.resources.RefreshAnchoring;
import ru.jimmo.edt.sonarq.ui.resources.WorkspaceFiles;
import ru.jimmo.edt.sonarq.ui.settings.AnalysisLaunchConfigFactory;
import ru.jimmo.edt.sonarq.ui.settings.PreferenceConstants;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingStore;
import ru.jimmo.edt.sonarq.ui.settings.SecureTokenStore;
import ru.jimmo.edt.sonarq.ui.settings.SonarConnectionFactory;
import ru.jimmo.edt.sonarq.ui.suppress.SuppressedIssue;
import ru.jimmo.edt.sonarq.ui.suppress.SuppressionApplier;
import ru.jimmo.edt.sonarq.ui.suppress.SuppressionMessages;
import ru.jimmo.edt.sonarq.ui.sync.ProjectRefreshInputs;
import ru.jimmo.edt.sonarq.ui.sync.RefreshInputsFactory;

/** The SonarQube Issues view: a full-height tree of issues grouped by file, rule or severity. */
public class SonarIssuesView extends ViewPart
{
    /** The view id. */
    public static final String VIEW_ID = "ru.jimmo.edt.sonarq.ui.views.issues"; //$NON-NLS-1$

    /** The EDT nature of a 1C configuration project (see {@link #isOneCProject}). */
    private static final String V8_CONFIGURATION_NATURE = "com._1c.g5.v8.dt.core.V8ConfigurationNature"; //$NON-NLS-1$

    /** The EDT nature of a 1C extension project (see {@link #isOneCProject}). */
    private static final String V8_EXTENSION_NATURE = "com._1c.g5.v8.dt.core.V8ExtensionNature"; //$NON-NLS-1$

    /** The conventional source folder of a 1C project (see {@link #isOneCProject}). */
    private static final String SOURCE_FOLDER_NAME = "src"; //$NON-NLS-1$

    private static final int LOCATION_COLUMN_WIDTH = 260;
    private static final int SEVERITY_COLUMN_WIDTH = 90;
    private static final int RULE_COLUMN_WIDTH = 140;
    private static final int MESSAGE_COLUMN_WIDTH = 400;

    private Display display;
    private TreeViewer viewer;
    private Label statusLabel;
    private Link errorDetailsLink;
    private Composite bannerComposite;
    private Label bannerLabel;
    private Link bannerLink;
    private final IssuesViewModel model = new IssuesViewModel();
    private IssueGrouping grouping = IssueGrouping.BY_FILE;
    private final IssueFilterState state = new IssueFilterState();
    private final RefreshGeneration refreshGeneration = new RefreshGeneration();
    private Job refreshJob;
    /** The running server analysis, {@code null} when there is none. Independent of {@link #refreshJob}. */
    private Job analysisJob;
    private TreeColumn severityColumn;
    private TreeColumn ruleColumn;
    private final IssueColumnWidths columnWidths = new IssueColumnWidths();

    @Override
    public void createPartControl(Composite parent)
    {
        display = parent.getDisplay();
        Composite root = new Composite(parent, SWT.NONE);
        root.setLayout(new GridLayout(1, false));

        createBanner(root);

        Text filterText = new Text(root, SWT.SEARCH | SWT.ICON_SEARCH | SWT.BORDER);
        filterText.setMessage(Messages.IssuesView_FilterText_Hint);
        filterText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        filterText.addModifyListener(event ->
        {
            state.setText(filterText.getText());
            viewer.refresh();
        });

        viewer = new TreeViewer(root, SWT.MULTI | SWT.H_SCROLL | SWT.V_SCROLL | SWT.FULL_SELECTION);
        viewer.getTree().setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        viewer.getTree().setHeaderVisible(true);
        viewer.setContentProvider(new IssueTreeContentProvider());
        viewer.addFilter(new IssueViewerFilter(state));
        createColumns();
        ColumnViewerToolTipSupport.enableFor(viewer);

        viewer.addDoubleClickListener(event ->
        {
            Object element = ((IStructuredSelection)event.getSelection()).getFirstElement();
            if (element instanceof IssueEntry entry)
            {
                LoadedIssues loaded = model.loaded();
                if (loaded != null && IssueNavigation.open(getSite().getPage(), loaded.project(), entry)
                        == IssueNavigation.OpenOutcome.FILE_UNAVAILABLE)
                {
                    applyFileUnavailableStatus(entry);
                }
            }
            else if (element instanceof IssueSuperGroup superGroup)
            {
                viewer.setExpandedState(superGroup, !viewer.getExpandedState(superGroup));
            }
            else if (element instanceof IssueGroup group)
            {
                viewer.setExpandedState(group, !viewer.getExpandedState(group));
            }
        });

        hookContextMenu();

        createStatusRow(root);

        createToolBar();
    }

    /**
     * Creates the status row: a status label that fills the available width, plus an initially hidden
     * "Details" link shown only while an error status is displayed (see {@link #setErrorDetailsVisible}).
     * The link only ever opens its dialog from its own {@link SelectionListener} - i.e. on an explicit user
     * click - never automatically, so a background refresh (see {@link ru.jimmo.edt.sonarq.ui.sync.AutoSyncScheduler})
     * can never pop it up.
     *
     * @param root the parent composite, not {@code null}
     */
    private void createStatusRow(Composite root)
    {
        Composite statusRow = new Composite(root, SWT.NONE);
        statusRow.setLayout(new GridLayout(2, false));
        statusRow.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        statusLabel = new Label(statusRow, SWT.NONE);
        statusLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        statusLabel.setText(Messages.IssuesView_Status_NotConfigured);

        errorDetailsLink = new Link(statusRow, SWT.NONE);
        errorDetailsLink.setText("<a>" + Messages.IssuesView_Error_DetailsLink + "</a>"); //$NON-NLS-1$ //$NON-NLS-2$
        GridData linkData = new GridData(SWT.RIGHT, SWT.CENTER, false, false);
        linkData.exclude = true;
        errorDetailsLink.setLayoutData(linkData);
        errorDetailsLink.setVisible(false);
        errorDetailsLink.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> showErrorDetails()));
    }

    private void createBanner(Composite root)
    {
        bannerComposite = new Composite(root, SWT.NONE);
        bannerComposite.setLayout(new GridLayout(2, false));
        GridData bannerData = new GridData(SWT.FILL, SWT.CENTER, true, false);
        bannerData.exclude = true;
        bannerComposite.setLayoutData(bannerData);
        bannerComposite.setVisible(false);

        bannerLabel = new Label(bannerComposite, SWT.NONE);
        bannerLabel.setLayoutData(new GridData(SWT.LEFT, SWT.CENTER, false, false));

        bannerLink = new Link(bannerComposite, SWT.NONE);
        bannerLink.setLayoutData(new GridData(SWT.LEFT, SWT.CENTER, false, false));
        bannerLink.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> launchAnalysis()));
    }

    private void createToolBar()
    {
        IToolBarManager toolBar = getViewSite().getActionBars().getToolBarManager();
        toolBar.add(createRefreshAction());
        toolBar.add(createRunAnalysisAction());
        toolBar.add(createProjectAction());
        toolBar.add(new Separator());
        toolBar.add(createSeverityMenuAction());
        toolBar.add(createTypeMenuAction());
        toolBar.add(new Separator());
        toolBar.add(createGroupByFileAction());
        toolBar.add(createGroupByRuleAction());
        toolBar.add(createGroupBySeverityAction());
        toolBar.update(true);
    }

    private Action createRefreshAction()
    {
        Action action = new Action(Messages.IssuesView_RefreshAction, IAction.AS_PUSH_BUTTON)
        {
            @Override
            public void run()
            {
                refreshIssues();
            }
        };
        applyToolbarIcon(action, "icons/refresh.png", Messages.IssuesView_RefreshAction); //$NON-NLS-1$
        return action;
    }

    private Action createRunAnalysisAction()
    {
        Action action = new Action(Messages.IssuesView_RunAnalysisAction, IAction.AS_PUSH_BUTTON)
        {
            @Override
            public void run()
            {
                launchAnalysis();
            }
        };
        applyToolbarIcon(action, "icons/run.png", Messages.IssuesView_RunAnalysisAction); //$NON-NLS-1$
        return action;
    }

    private Action createProjectAction()
    {
        Action projects = new Action(Messages.IssuesView_ProjectMenu, IAction.AS_DROP_DOWN_MENU)
        {
        };
        projects.setMenuCreator(new ProjectMenuCreator());
        applyToolbarIcon(projects, "icons/project.png", Messages.IssuesView_ProjectMenu); //$NON-NLS-1$
        return projects;
    }

    private Action createSeverityMenuAction()
    {
        Action severity = new Action(Messages.IssuesView_SeverityMenu, IAction.AS_DROP_DOWN_MENU)
        {
        };
        severity.setMenuCreator(new SeverityMenuCreator());
        applyToolbarIcon(severity, "icons/severity.png", Messages.IssuesView_SeverityMenu); //$NON-NLS-1$
        return severity;
    }

    private Action createTypeMenuAction()
    {
        Action type = new Action(Messages.IssuesView_TypeMenu, IAction.AS_DROP_DOWN_MENU)
        {
        };
        type.setMenuCreator(new TypeMenuCreator());
        applyToolbarIcon(type, "icons/type.png", Messages.IssuesView_TypeMenu); //$NON-NLS-1$
        return type;
    }

    private Action createGroupByFileAction()
    {
        Action action = new Action(Messages.IssuesView_GroupByFile, IAction.AS_RADIO_BUTTON)
        {
            @Override
            public void run()
            {
                grouping = IssueGrouping.BY_FILE;
                rebuildTree();
            }
        };
        action.setChecked(true);
        applyToolbarIcon(action, "icons/groupfile.png", Messages.IssuesView_GroupByFile); //$NON-NLS-1$
        return action;
    }

    private Action createGroupByRuleAction()
    {
        Action action = new Action(Messages.IssuesView_GroupByRule, IAction.AS_RADIO_BUTTON)
        {
            @Override
            public void run()
            {
                grouping = IssueGrouping.BY_RULE;
                rebuildTree();
            }
        };
        applyToolbarIcon(action, "icons/grouprule.png", Messages.IssuesView_GroupByRule); //$NON-NLS-1$
        return action;
    }

    private Action createGroupBySeverityAction()
    {
        Action action = new Action(Messages.IssuesView_GroupBySeverity, IAction.AS_RADIO_BUTTON)
        {
            @Override
            public void run()
            {
                grouping = IssueGrouping.BY_SEVERITY;
                rebuildTree();
            }
        };
        applyToolbarIcon(action, "icons/severity.png", Messages.IssuesView_GroupBySeverity); //$NON-NLS-1$
        return action;
    }

    /**
     * Switches a toolbar action from a text label to an icon, moving its label to the hover tooltip
     * (issue #4 point 7): JFace renders a toolbar {@link Action} icon-only once an image descriptor is set,
     * while the action text set at construction time remains its accessible name and drop-down/menu label.
     * The descriptor is resolved the same way the view's own extension-point icon is (bundle-relative path
     * under {@code icons/}, resolved through {@link AbstractUIPlugin#imageDescriptorFromPlugin}), and the
     * matching {@code @2x} file next to it is picked up automatically on HiDPI displays.
     *
     * @param action the action to update, not {@code null}
     * @param iconPath the bundle-relative icon path, e.g. {@code "icons/refresh.png"}, not {@code null}
     * @param tooltip the action's current label, reused as the tooltip text, not {@code null}
     */
    private static void applyToolbarIcon(Action action, String iconPath, String tooltip)
    {
        ImageDescriptor descriptor = AbstractUIPlugin.imageDescriptorFromPlugin(SonarqPlugin.PLUGIN_ID, iconPath);
        action.setImageDescriptor(descriptor);
        action.setToolTipText(tooltip);
    }

    /** A hideable column of the issue tree; see {@link #hiddenColumnFor} (issue #3). */
    enum IssueColumn
    {
        /** The location/line-number column; never auto-hidden. */
        LOCATION,

        /** The severity column. */
        SEVERITY,

        /** The rule column. */
        RULE,

        /** The message column; never auto-hidden. */
        MESSAGE
    }

    /**
     * Decides which issue-tree columns merely repeat the active grouping's structure on every row, and
     * should therefore auto-hide (issue #3): grouping by Rule repeats the rule key in the Rule column on
     * every row; grouping by Severity nests rule groups under each severity (see {@link IssueSuperGroup}),
     * so both the Severity column and the Rule column repeat the enclosing node's value on every row.
     * Grouping by File hides nothing, since the Location column then shows each row's line number, which is
     * useful.
     *
     * <p>Pure and SWT-free by design, so it can be unit-tested without a display.
     *
     * @param activeGrouping the active grouping mode, not {@code null}
     * @return the columns to hide, never {@code null}; empty when no column is redundant
     */
    static Set<IssueColumn> hiddenColumnFor(IssueGrouping activeGrouping)
    {
        return switch (activeGrouping)
        {
            case BY_RULE -> EnumSet.of(IssueColumn.RULE);
            case BY_SEVERITY -> EnumSet.of(IssueColumn.SEVERITY, IssueColumn.RULE);
            case BY_FILE -> EnumSet.noneOf(IssueColumn.class);
        };
    }

    /**
     * Hides whichever columns {@link #hiddenColumnFor} reports for the current {@link #grouping}, and
     * restores the rest. Hiding zeroes a column's width and disables resizing rather than disposing the
     * column, so the tree's column indices stay stable and {@link #createColumns()} only ever runs once.
     *
     * <p>Runs on every {@link #rebuildTree()}, i.e. after every refresh - including the unattended auto-sync
     * ones - so it must not touch a column whose hidden state did not change: re-applying the designed width
     * would throw away whatever width the user dragged the column to. {@link IssueColumnWidths} owns that
     * decision and the remembered widths.
     */
    private void applyColumnVisibility()
    {
        Set<IssueColumn> columnsToHide = hiddenColumnFor(grouping);
        applyColumnHidden(IssueColumn.SEVERITY, severityColumn, SEVERITY_COLUMN_WIDTH,
            columnsToHide.contains(IssueColumn.SEVERITY));
        applyColumnHidden(IssueColumn.RULE, ruleColumn, RULE_COLUMN_WIDTH,
            columnsToHide.contains(IssueColumn.RULE));
    }

    /**
     * Applies one column's requested hidden state, leaving its width alone when the state did not change.
     *
     * @param id the column's identity in {@link #columnWidths}, not {@code null}
     * @param column the tree column to update, not {@code null}
     * @param defaultWidth the column's designed width, used when no user width was ever remembered
     * @param hide {@code true} to hide the column, {@code false} to show it
     */
    private void applyColumnHidden(IssueColumn id, TreeColumn column, int defaultWidth, boolean hide)
    {
        OptionalInt width = columnWidths.widthFor(id, hide, column.getWidth(), defaultWidth);
        if (width.isEmpty())
        {
            return;
        }
        column.setWidth(width.getAsInt());
        column.setResizable(!hide);
    }

    private void createColumns()
    {
        addColumn(Messages.IssuesView_Column_Location, LOCATION_COLUMN_WIDTH, element ->
        {
            // The counts must describe the rows actually shown under the node, not every row it holds: the
            // tree's IssueViewerFilter hides entries rejected by the same state, so an unfiltered count would
            // claim "File.bsl (12)" over two visible children.
            if (element instanceof IssueSuperGroup superGroup)
            {
                return superGroup.label() + " (" + state.countMatching(superGroup) + ')'; //$NON-NLS-1$
            }
            if (element instanceof IssueGroup group)
            {
                return group.label() + " (" + state.countMatching(group) + ')'; //$NON-NLS-1$
            }
            int line = ((IssueEntry)element).issue().line();
            return line > 0 ? String.valueOf(line) : ""; //$NON-NLS-1$
        });
        severityColumn = addColumn(Messages.IssuesView_Column_Severity, SEVERITY_COLUMN_WIDTH,
            element -> element instanceof IssueEntry entry ? entry.issue().severity().name() : ""); //$NON-NLS-1$
        ruleColumn = addColumn(Messages.IssuesView_Column_Rule, RULE_COLUMN_WIDTH,
            element -> element instanceof IssueEntry entry ? entry.issue().ruleKey() : ""); //$NON-NLS-1$
        addColumn(Messages.IssuesView_Column_Message, MESSAGE_COLUMN_WIDTH,
            element -> element instanceof IssueEntry entry ? entry.issue().message() : ""); //$NON-NLS-1$
    }

    private TreeColumn addColumn(String title, int width, Function<Object, String> textProvider)
    {
        TreeViewerColumn column = new TreeViewerColumn(viewer, SWT.NONE);
        column.getColumn().setText(title);
        column.getColumn().setWidth(width);
        column.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return textProvider.apply(element);
            }

            @Override
            public Color getForeground(Object element)
            {
                if (element instanceof IssueEntry entry && entry.relativePath() == null)
                {
                    return viewer.getControl().getDisplay().getSystemColor(SWT.COLOR_GRAY);
                }
                return null;
            }

            @Override
            public String getToolTipText(Object element)
            {
                if (element instanceof IssueEntry entry && entry.relativePath() == null)
                {
                    return Messages.IssuesView_FileMissing_Tooltip;
                }
                return null;
            }
        });
        return column.getColumn();
    }

    /**
     * Rebuilds the tree from the current snapshot, keeping the user's expanded nodes and selection.
     *
     * <p>{@link TreeViewer#setInput} resets both, and this runs on every refresh - including the unattended
     * background auto-sync ones, while the user is reading the tree - and on the in-place update after a
     * single quick-suppress. Both used to collapse everything (review minor M8).
     *
     * <p>Restoration is keyed on {@link #elementKey}, not on the elements themselves: the tree nodes are
     * records, so their equality is structural, and both paths that rebuild the tree change that structure.
     * A suppression renumbers the issues below it in the file, and a refresh brings fresh issues altogether,
     * so the rebuilt nodes are not {@code equals} to the captured ones even where they represent the same
     * file, rule or issue - JFace's own element-identity restoration would drop exactly the nodes the user is
     * looking at.
     */
    private void rebuildTree()
    {
        applyColumnVisibility();
        Set<String> expandedKeys = elementKeys(viewer.getExpandedElements());
        Set<String> selectedKeys = elementKeys(viewer.getStructuredSelection().toArray());
        LoadedIssues loaded = model.loaded();
        if (loaded == null)
        {
            viewer.setInput(List.of());
            return;
        }
        List<Object> roots = IssueTreeBuilder.build(loaded.snapshot().issues(), loaded.projectKey(),
            loaded.pathPrefix(), grouping);
        viewer.setInput(roots);
        viewer.setExpandedElements(elementsForKeys(roots, expandedKeys, false).toArray());
        List<Object> selection = elementsForKeys(roots, selectedKeys, true);
        if (!selection.isEmpty())
        {
            viewer.setSelection(new StructuredSelection(selection), true);
        }
    }

    /**
     * Maps tree elements to their {@link #elementKey} identities.
     *
     * @param elements the elements, not {@code null}
     * @return their keys, never {@code null}
     */
    private static Set<String> elementKeys(Object[] elements)
    {
        Set<String> keys = new HashSet<>();
        for (Object element : elements)
        {
            keys.add(elementKey(element));
        }
        return keys;
    }

    /**
     * Computes the stable identity of an issue-tree node, used to carry expansion and selection across a
     * rebuild (see {@link #rebuildTree}).
     *
     * <p>Stable means: unchanged by anything a rebuild does to the node's contents. A group is therefore
     * keyed on its label alone - the file path, rule key or severity name it groups by - and not on the
     * issues it holds, whose count and line numbers change on every refresh. An issue is keyed on its
     * {@link SonarIssue#key()}, which local analysis derives from rule and location and a server assigns; its
     * line number is deliberately not part of the key, since a quick-suppress shifts it.
     *
     * <p>The type prefix keeps the three node kinds apart, so a file named like a rule cannot inherit the
     * other's expansion state. Two same-labelled groups under different parents (the by-severity tree nests
     * rule groups under each severity, and one rule can report issues at more than one severity) do share a
     * key and are therefore expanded together - harmless, and the alternative, keying on the parent chain,
     * would break as soon as a rule's issues move between severities.
     *
     * <p>Pure and SWT-free by design, so it can be unit-tested without a display.
     *
     * @param element a tree node ({@link IssueSuperGroup}, {@link IssueGroup} or {@link IssueEntry}), not
     *     {@code null}
     * @return the node's stable key, never {@code null}
     */
    static String elementKey(Object element)
    {
        if (element instanceof IssueSuperGroup superGroup)
        {
            return "S:" + superGroup.label(); //$NON-NLS-1$
        }
        if (element instanceof IssueGroup group)
        {
            return "G:" + group.label(); //$NON-NLS-1$
        }
        if (element instanceof IssueEntry entry)
        {
            return "E:" + entry.issue().key(); //$NON-NLS-1$
        }
        return "?:" + element; //$NON-NLS-1$
    }

    /**
     * Collects the nodes of a freshly built tree whose {@link #elementKey} is in {@code keys}.
     *
     * <p>Walks the whole tree, which is at most three levels deep (see {@link IssueTreeBuilder#build}).
     * Leaves are only collected when asked for: expansion applies to group nodes alone, while selection can
     * name an individual issue.
     *
     * <p>Pure and SWT-free by design, so it can be unit-tested without a display.
     *
     * @param roots the rebuilt tree's top-level nodes, not {@code null}
     * @param keys the keys to look for, not {@code null}
     * @param includeEntries {@code true} to also match {@link IssueEntry} leaves
     * @return the matching nodes, never {@code null}
     */
    static List<Object> elementsForKeys(List<Object> roots, Set<String> keys, boolean includeEntries)
    {
        List<Object> found = new ArrayList<>();
        if (keys.isEmpty())
        {
            return found;
        }
        for (Object root : roots)
        {
            collectMatching(root, keys, includeEntries, found);
        }
        return found;
    }

    /**
     * Adds {@code node} and, recursively, its children to {@code found} when their key is in {@code keys}.
     *
     * @param node the node to test, not {@code null}
     * @param keys the keys to look for, not {@code null}
     * @param includeEntries {@code true} to also match {@link IssueEntry} leaves
     * @param found the accumulator, not {@code null}, mutated in place
     */
    private static void collectMatching(Object node, Set<String> keys, boolean includeEntries, List<Object> found)
    {
        boolean isEntry = node instanceof IssueEntry;
        if ((includeEntries || !isEntry) && keys.contains(elementKey(node)))
        {
            found.add(node);
        }
        if (node instanceof IssueSuperGroup superGroup)
        {
            for (IssueGroup group : superGroup.groups())
            {
                collectMatching(group, keys, includeEntries, found);
            }
        }
        else if (includeEntries && node instanceof IssueGroup group)
        {
            // Only the selection ever names a leaf; expansion never does, and a large snapshot holds tens of
            // thousands of them.
            for (IssueEntry entry : group.entries())
            {
                collectMatching(entry, keys, includeEntries, found);
            }
        }
    }

    /**
     * Installs a context menu on the issue tree offering "Suppress issue" for a suppressible selection.
     */
    private void hookContextMenu()
    {
        MenuManager menuManager = new MenuManager();
        menuManager.setRemoveAllWhenShown(true);
        menuManager.addMenuListener(this::fillContextMenu);
        viewer.getTree().setMenu(menuManager.createContextMenu(viewer.getTree()));
    }

    /**
     * Adds the suppress action to the context menu when the selected entry can be quick-suppressed.
     *
     * @param manager the context menu manager, not {@code null}
     */
    private void fillContextMenu(IMenuManager manager)
    {
        IssueEntry entry = suppressibleSelection();
        // Captured with the entry: a refresh may replace the list while the menu is open.
        LoadedIssues loaded = model.loaded();
        if (entry != null)
        {
            manager.add(new Action(Messages.IssuesView_SuppressAction)
            {
                @Override
                public void run()
                {
                    suppressIssue(loaded.project(), entry);
                }
            });
        }
    }

    /**
     * Returns the selected issue entry when it can be quick-suppressed - it maps to a file and has a rule key
     * and a positive line - or {@code null} otherwise.
     *
     * @return the suppressible entry, or {@code null}
     */
    private IssueEntry suppressibleSelection()
    {
        Object element = ((IStructuredSelection)viewer.getSelection()).getFirstElement();
        if (model.loaded() != null && element instanceof IssueEntry entry && entry.relativePath() != null
            && entry.issue().line() > 0 && !entry.issue().ruleKey().isEmpty())
        {
            return entry;
        }
        return null;
    }

    /**
     * Inserts BSL Language Server suppression comments around the issue's line, so the false-positive stops
     * being reported, then updates the tree and markers in place.
     *
     * <p>The in-memory renumbering only runs when {@link SuppressionApplier#apply} reports it really wrote
     * the comment pair. A refused or guarded-away edit leaves the file unchanged, so shifting the model
     * after it would desynchronize the two and make the next suppression in the same file wrap the wrong
     * lines; on such a no-op this action simply does nothing.
     *
     * @param project the project the entry was loaded for, not {@code null}
     * @param entry the issue entry to suppress, not {@code null}
     */
    private void suppressIssue(IProject project, IssueEntry entry)
    {
        IFile file = project.getFile(entry.relativePath());
        try
        {
            // A file changed behind the workspace's back (a git checkout run outside EDT) is not in the
            // resource tree until something refreshes it. That used to happen only inside marker
            // synchronization, which is skipped entirely when editor markers are switched off, so this action
            // silently did nothing for such a file (review minor M11).
            if (!WorkspaceFiles.existsAfterRefresh(file))
            {
                applyFileUnavailableStatus(entry);
                return;
            }
            SuppressionResult result = SuppressionApplier.apply(file, entry.issue().line(),
                entry.issue().ruleKey(), entry.issue().lineAnchor(), getSite().getPage());
            if (result.inserted())
            {
                applySuppressionLineShift(project, entry, result.line());
            }
            else
            {
                applySuppressionRefusedStatus(result.outcome());
            }
        }
        catch (CoreException | BadLocationException e)
        {
            SonarqPlugin.getInstance().getLog().error(e.getMessage(), e);
        }
    }

    /**
     * Tells the user, on the status line, that an issue's file is not in the project - instead of leaving a
     * double-click or a "Suppress issue" click looking like it did nothing at all (review minor M11).
     *
     * <p>Deliberately not a dialog: nothing in this view may pop up a modal window outside an explicit user
     * click on the "Details" link (see {@link #showErrorDetails}). This is a note, not a failure, so
     * the model is left alone and the next state change replaces the note.
     *
     * @param entry the entry whose file could not be resolved, not {@code null}
     */
    private void applyFileUnavailableStatus(IssueEntry entry)
    {
        String path = entry.relativePath() != null ? entry.relativePath() : entry.issue().componentKey();
        showNote(NLS.bind(Messages.IssuesView_FileUnavailable, path));
    }

    /**
     * Tells the user, on the status line, that the suppression wrote nothing and why - most importantly when
     * the flagged line could no longer be verified, which is a refusal by design and not a failure.
     *
     * <p>Same channel and same reasoning as {@link #applyFileUnavailableStatus}: a note, never a dialog, so
     * that nothing in this view can pop up a modal window outside an explicit click on the "Details" link.
     *
     * @param outcome the refusal, not {@code null}
     */
    private void applySuppressionRefusedStatus(SuppressionOutcome outcome)
    {
        showNote(SuppressionMessages.describe(outcome));
    }

    /**
     * Shows a transient note on the status line, until the next state change renders the model again.
     *
     * @param text the note, not {@code null}
     */
    private void showNote(String text)
    {
        statusLabel.setText(text);
        statusLabel.setToolTipText(text);
        setErrorDetailsVisible(false);
        statusLabel.getParent().layout();
    }

    /**
     * Applies the same in-place model update {@link #suppressIssue} performs, for a suppression that was
     * applied from outside this view - the Problems view's "Suppress" quick fix (see
     * {@code ru.jimmo.edt.sonarq.ui.suppress.SuppressMarkerResolution}). Without it the file would grow by
     * the two comment lines while this view kept the old line numbers, which is the same desynchronization
     * as shifting after a no-op, only from the other direction.
     *
     * <p>Does nothing when the view holds no issues yet, when its controls are gone, when the suppression
     * happened in another project than the one on screen, or when the suppressed issue is not part of the
     * current snapshot (a refresh has since replaced it) - see {@link SuppressedIssue#locateIn}, which owns
     * that decision. Must be called on the UI thread, as marker resolutions are.
     *
     * @param suppressed the project-scoped identity of the issue that was just suppressed, may be
     *     {@code null}, in which case nothing happens
     * @param codeLine the 1-based line the comment pair was really wrapped around, which the quick fix's own
     *     anchor lookup may have moved away from the line the marker recorded
     */
    public void issueSuppressedExternally(SuppressedIssue suppressed, int codeLine)
    {
        if (suppressed == null || viewer == null || viewer.getControl().isDisposed())
        {
            return;
        }
        LoadedIssues loaded = model.loaded();
        if (loaded != null)
        {
            suppressed.locateIn(loaded.project(), loaded.snapshot()).ifPresent(issue -> applySuppressionLineShift(
                loaded.project(), new IssueEntry(issue, loaded.relativePathOf(issue)), codeLine));
        }
    }

    /**
     * Updates the loaded snapshot in place right after a successful quick-suppress, instead of
     * relying on the next asynchronous {@link #refreshIssues()} (which can take seconds, or a full
     * re-analysis in local analysis mode) to catch up.
     *
     * <p>Without this, suppressing a second issue in the same file before that refresh completes would read
     * a stale line number for it - {@link SuppressionLineShift#applyAfterSuppress} is what keeps every other
     * issue in the file numbered correctly for the comment pair {@link SuppressionApplier#apply} just wrote,
     * so this method never needs a fresh server or local-analysis round-trip to stay correct (issue #7
     * follow-up). Only ever called once an insertion is known to have happened.
     *
     * <p>The edit also retires the current {@link RefreshGeneration}. A refresh may well be in flight - in
     * local-analysis mode a large configuration takes minutes - and its results were computed from the
     * sources as they were before these two comment lines existed. Letting such a result through would
     * replace the snapshot just shifted here with pre-edit line numbers, and re-sync pre-edit markers on top
     * of an already-edited file: the very desynchronization this method exists to prevent, only reintroduced
     * from behind. {@link #scheduleMarkerSync} reads the generation after the bump, so the marker sync
     * started right below is still applied; the dropped refresh leaves the status line without its
     * completion callback, so {@link IssuesViewModel#snapshotEdited} ends it instead.
     *
     * @param project the project whose file was edited, not {@code null}
     * @param entry the entry that was just suppressed, not {@code null}
     * @param codeLine the 1-based line the comment pair was really wrapped around (see
     *     {@link SuppressionResult#line()}), which the anchor lookup may have moved away from
     *     {@link SonarIssue#line()}
     */
    private void applySuppressionLineShift(IProject project, IssueEntry entry, int codeLine)
    {
        // Fence the marker synchronizations already in flight for this project: they were produced from the
        // pre-edit sources and would put pre-edit line numbers back onto a file that has just grown by two
        // lines. Published here, and not only by the job #scheduleMarkerSync creates below, because that
        // method returns without creating one when the user switched editor markers off. The persisted anchor
        // memory is stale for the same reason, whatever the state of the markers.
        long stateVersion = MarkerStateVersion.publish(project);
        AnchorMemory.suppressionApplied(project, entry.relativePath(), entry.issue().key(), codeLine);
        LoadedIssues loaded = model.loaded();
        if (loaded == null || !loaded.project().equals(project))
        {
            return;
        }
        // Shifted through the snapshot overload, which carries the server total over, so the truncation
        // warning ("Showing first N of M") survives a suppression.
        model.snapshotEdited(
            SuppressionLineShift.applyAfterSuppress(loaded.snapshot(), entry.issue(), codeLine));
        refreshGeneration.invalidate();
        rebuildTree();
        scheduleMarkerSync(stateVersion);
        render();
    }

    /**
     * Makes a project the current one. The previous project's issues leave the screen at once, whether or not
     * the new project can be loaded.
     *
     * @param project the project, not {@code null}
     */
    private void selectProject(IProject project)
    {
        if (model.select(project))
        {
            rebuildTree();
            render();
        }
    }

    /** Cancels the refresh of this view, if one is running. A server analysis is not affected. */
    private void cancelRefresh()
    {
        if (refreshJob != null)
        {
            refreshJob.cancel();
            refreshJob = null;
        }
    }

    /**
     * Reloads the issues of the current project, replacing a refresh that is still running.
     *
     * <p>{@link Job#cancel()} only asks the previous job to stop. Two of the same project still never overlap,
     * because both carry a {@link ru.jimmo.edt.sonarq.ui.sync.ProjectAnalysisRule}, and a superseded result
     * never reaches the tree, because its {@link #refreshGeneration} is no longer current. Refreshes of two
     * projects may overlap while the cancelled one winds down, which is safe: report directories are per
     * project key and the engine installation has a lock of its own.
     */
    private void refreshIssues()
    {
        long generation = refreshGeneration.start();
        cancelRefresh();
        IProject project = projectToUse();
        if (project != null)
        {
            selectProject(project);
        }
        Optional<ProjectRefreshInputs> resolved = RefreshInputsFactory.create(project);
        if (resolved.isEmpty())
        {
            model.notConfigured();
            render();
            return;
        }
        ProjectRefreshInputs inputs = resolved.get();
        IIssueProvider provider = inputs.provider();
        model.refreshStarted();
        render();
        if (provider instanceof LocalIssueProvider local)
        {
            local.setPhaseListener(phase -> postToUi(() -> onRefreshPhase(generation, phase)));
        }
        // Read here, on the UI thread that owns the model, and handed to the background callback as a value:
        // these are the fingerprints this view already knows for its issues, and they are the only ones that
        // survive a refresh when the user switched editor markers off (see IssueAnchors).
        LoadedIssues loaded = model.loaded();
        Map<String, String> knownAnchors = IssueAnchors.anchorsOf(loaded != null ? loaded.snapshot() : null);
        Job job = new RefreshIssuesJob(provider, project, inputs.binding(), null,
            result -> postToUi(() -> onRefreshFinished(generation, inputs, result)),
            new RefreshAnchoring(inputs, knownAnchors));
        job.addJobChangeListener(new JobChangeAdapter()
        {
            @Override
            public void done(IJobChangeEvent event)
            {
                // Queued after the job's own callback, so it only finds a refresh that never reported.
                postToUi(() -> onRefreshJobDone(generation, event.getResult()));
            }
        });
        refreshJob = job;
        job.schedule();
    }

    private IProject projectToUse()
    {
        return model.project() != null ? model.project() : firstOpenProject();
    }

    /**
     * Queues work for the UI thread. Safe to call from a job that outlives the workbench window.
     *
     * @param work the work, not {@code null}
     * @return {@code false} when the display is gone and the work will never run
     */
    private boolean postToUi(Runnable work)
    {
        try
        {
            display.asyncExec(work);
            return true;
        }
        catch (SWTException e)
        {
            // The display was disposed: the workbench is closing and there is nothing left to update.
            return false;
        }
    }

    private boolean isClosed()
    {
        return viewer.getControl().isDisposed();
    }

    private void onRefreshPhase(long generation, String phase)
    {
        if (!isClosed() && refreshGeneration.isCurrent(generation) && model.refreshing())
        {
            model.refreshPhase(phase);
            render();
        }
    }

    /**
     * Ends a refresh whose job finished without calling back, which is what a cancelled one does.
     *
     * @param generation the refresh generation the job belongs to
     * @param result the job result, not {@code null}
     */
    private void onRefreshJobDone(long generation, IStatus result)
    {
        if (isClosed() || !refreshGeneration.isCurrent(generation) || !model.refreshing())
        {
            return;
        }
        if (result.getSeverity() == IStatus.ERROR)
        {
            model.refreshFailed(result.getMessage());
        }
        else
        {
            model.refreshCancelled();
        }
        render();
    }

    /**
     * Launches a SonarQube analysis of the current project.
     *
     * <p>In local analysis mode there is no separate "launch": every refresh runs the BSL Language Server, so
     * this simply refreshes. In server mode the {@link AnalysisJob} does everything that needs the network or
     * git, including finding out what the upload would overwrite, and comes back to the UI thread only to ask
     * (see {@link #confirmAnalysis}). One analysis runs at a time; a refresh does not interrupt it.
     */
    private void launchAnalysis()
    {
        if (isLocalMode())
        {
            refreshIssues();
            return;
        }
        if (analysisJob != null)
        {
            showNote(Messages.Analysis_AlreadyRunning);
            return;
        }
        IProject project = projectToUse();
        if (project != null)
        {
            selectProject(project);
        }
        ProjectBinding binding = project != null ? new ProjectBindingStore().load(project) : null;
        Optional<SonarConnection> connection = new SonarConnectionFactory().create();
        if (project == null || project.getLocation() == null || !binding.isConfigured() || connection.isEmpty())
        {
            showNote(Messages.IssuesView_Status_NotConfigured);
            return;
        }
        scheduleAnalysis(project, binding, connection.get());
    }

    private void scheduleAnalysis(IProject project, ProjectBinding binding, SonarConnection connection)
    {
        AnalysisLaunchConfig config = new AnalysisLaunchConfigFactory().create();
        String ciSecret = new SecureTokenStore().loadCiSecret(config.ciUrl());
        Path stateLocation = Path.of(SonarqPlugin.getInstance().getStateLocation().toOSString());
        ISonarServerClient client = SonarHttpClients.shared(connection);
        AnalysisRequest request =
            new AnalysisRequest(project, binding, connection, config, ciSecret, stateLocation, client);
        AnalysisJob job = new AnalysisJob(request,
            (target, cancelled) -> UiQuestion.ask(this::postToUi,
                () -> confirmAnalysis(target, binding.projectKey()), cancelled),
            () -> postToUi(() -> onAnalysisSucceeded(project)),
            text -> postToUi(() -> onAnalysisStatus(text)));
        job.addJobChangeListener(new JobChangeAdapter()
        {
            @Override
            public void done(IJobChangeEvent event)
            {
                postToUi(() -> onAnalysisJobDone(job, event.getResult()));
            }
        });
        model.analysisStarted(project);
        analysisJob = job;
        job.schedule();
    }

    /**
     * Asks whether an analysis may overwrite what the server has. Runs on the UI thread.
     *
     * @param target the target the job established, not {@code null}
     * @param projectKey the SonarQube project key, not {@code null}
     * @return {@code true} when the user agreed
     */
    private boolean confirmAnalysis(AnalysisTarget target, String projectKey)
    {
        if (isClosed())
        {
            return false;
        }
        // No parent: JFace then picks the topmost modal shell, which may be the job's own progress dialog.
        // Cancel is the default button, because the dialog appears unprompted while the user may be typing.
        MessageDialog dialog = new MessageDialog(null, AnalysisTargetMessages.title(target), null,
            AnalysisTargetMessages.question(target, projectKey), MessageDialog.WARNING, 1,
            IDialogConstants.OK_LABEL, IDialogConstants.CANCEL_LABEL);
        return dialog.open() == Window.OK;
    }

    private void onAnalysisSucceeded(IProject project)
    {
        // Another project may be on screen by now; its list has nothing to do with this analysis.
        if (!isClosed() && project.equals(model.project()))
        {
            model.analysisReported(null);
            refreshIssues();
        }
    }

    private void onAnalysisStatus(String text)
    {
        if (!isClosed())
        {
            model.analysisReported(text);
            render();
        }
    }

    private void onAnalysisJobDone(AnalysisJob job, IStatus result)
    {
        analysisJob = null;
        model.analysisFinished();
        if (isClosed())
        {
            return;
        }
        if (result.getSeverity() == IStatus.CANCEL)
        {
            model.analysisReported(job.uploaded() ? Messages.Analysis_WaitCancelled : Messages.Analysis_Cancelled);
        }
        else if (result.getSeverity() == IStatus.ERROR)
        {
            model.analysisReported(NLS.bind(Messages.IssuesView_Status_Error, headlineOf(result.getMessage())));
        }
        render();
    }

    /**
     * Tells whether the workspace is configured for local BSL Language Server analysis.
     *
     * @return {@code true} when {@link PreferenceConstants#PREF_MODE} is {@link PreferenceConstants#MODE_LOCAL}
     */
    private static boolean isLocalMode()
    {
        String mode = Platform.getPreferencesService().getString(SonarqPlugin.PLUGIN_ID,
            PreferenceConstants.PREF_MODE, PreferenceConstants.MODE_SERVER, null);
        return PreferenceConstants.MODE_LOCAL.equals(mode);
    }

    /**
     * Applies a finished refresh.
     *
     * <p>The snapshot arrives already anchored: the job reconciled it against the plug-in's persisted anchor
     * memory before calling back (see {@link IssueAnchoring}), which is where the file reads that must never
     * happen on the UI thread belong.
     *
     * @param generation the refresh generation this result belongs to
     * @param inputs the inputs the refresh ran with, which the issues have to be interpreted by, not
     *     {@code null}
     * @param result the refresh outcome, not {@code null}
     */
    private void onRefreshFinished(long generation, ProjectRefreshInputs inputs, RefreshResult result)
    {
        if (isClosed() || !refreshGeneration.isCurrent(generation))
        {
            return;
        }
        if (result.isError())
        {
            model.refreshFailed(result.errorMessage());
            render();
            return;
        }
        model.refreshLoaded(new LoadedIssues(inputs.project(), inputs.mappingProjectKey(),
            inputs.mappingPathPrefix(), RefreshIssuesJob.isLocalProvider(inputs.provider()), result.snapshot(),
            result.branchState()));
        rebuildTree();
        render();
        // The version this refresh reserved before it fetched, so a quick-suppress that landed in the
        // meantime supersedes these markers instead of being overwritten by them.
        scheduleMarkerSync(result.markerStateVersion());
    }

    /**
     * Shows the model on the status line and the banner. An error shows only its first line here; the full
     * text is in the tooltip and behind the "Details" link, which never opens by itself.
     */
    private void render()
    {
        statusLabel.setText(model.text());
        statusLabel.setToolTipText(model.tooltip());
        setErrorDetailsVisible(model.errorDetails() != null);
        statusLabel.getParent().layout();
        updateBanner();
    }

    /**
     * Extracts the first line of a (possibly multi-line) message, for use as a one-line status headline.
     *
     * @param message the full message, not {@code null}
     * @return the first line, or {@code message} unchanged if it has no line break
     */
    static String headlineOf(String message)
    {
        return message.lines().findFirst().orElse(""); //$NON-NLS-1$
    }

    /**
     * Opens the full error message in a read-only dialog. Called only from {@link #errorDetailsLink}'s own
     * {@link SelectionListener} - i.e. only in direct response to an explicit user click - never from
     * {@link #onRefreshFinished}, which can also run under the unattended background auto-sync timer.
     */
    private void showErrorDetails()
    {
        String details = model.errorDetails();
        if (details != null)
        {
            MessageDialog.openError(getSite().getShell(), Messages.IssuesView_Error_DetailsTitle, details);
        }
    }

    /**
     * Shows or hides the "Details" link, which only makes sense while an error status is displayed.
     *
     * @param visible {@code true} to show the link, {@code false} to hide and exclude it from the layout
     */
    private void setErrorDetailsVisible(boolean visible)
    {
        ((GridData)errorDetailsLink.getLayoutData()).exclude = !visible;
        errorDetailsLink.setVisible(visible);
        errorDetailsLink.getParent().layout();
    }

    /**
     * Schedules a {@link MarkerSyncJob} that replaces the workspace markers of the loaded issues' project
     * with markers derived from those issues, unless the user disabled editor markers.
     *
     * <p>The synchronization has to happen in a job of its own, scoped to the project's resource rule,
     * rather than in the refresh job that produced the snapshot: that job runs under a
     * {@link ru.jimmo.edt.sonarq.ui.sync.ProjectAnalysisRule}, which contains no resource rule (see
     * {@link MarkerSyncJob}).
     *
     * <p>Must run on the UI thread: it reads the view's fields once, into locals, before scheduling the
     * job so the job body never reads mutable view state from a background thread. Once the job completes,
     * its {@link MarkerSyncResult#missingFile()} count is posted back to the model on the
     * UI thread and folded into the status line, guarded by the same
     * {@link #refreshGeneration} check as {@link #onRefreshFinished} so a slow sync from a superseded
     * refresh cannot overwrite a newer one's status (issue #6).
     */
    private void scheduleMarkerSync(long stateVersion)
    {
        IPreferencesService preferences = Platform.getPreferencesService();
        if (!preferences.getBoolean(SonarqPlugin.PLUGIN_ID, PreferenceConstants.PREF_SHOW_MARKERS, true, null))
        {
            // Only the delivery of the anchors is switched off here. The anchors themselves were reconciled
            // and persisted by the refresh, and a suppression updates that memory through AnchorMemory - both
            // outside this gate, which is what keeps the safety net alive with markers off.
            return;
        }
        LoadedIssues loaded = model.loaded();
        long generation = refreshGeneration.current();
        new MarkerSyncJob(loaded.project(), loaded::entries,
            result -> postToUi(() -> applyMarkerSyncResult(generation, result)), stateVersion).schedule();
    }

    /**
     * Applies a completed marker sync's missing-file count to the status line, unless a newer refresh has
     * since started or the view has since been disposed.
     *
     * @param generation the {@link #refreshGeneration} the sync was started for
     * @param result the completed sync's outcome, not {@code null}
     */
    private void applyMarkerSyncResult(long generation, MarkerSyncResult result)
    {
        if (viewer.getControl().isDisposed() || !refreshGeneration.isCurrent(generation))
        {
            return;
        }
        model.missingFiles(result.missingFile());
        render();
    }

    /**
     * Picks the "showing first N of M" message that matches where the issues came from.
     *
     * <p>Local analysis caps its own report at {@code LocalIssueProvider#MAX_ISSUES} just as the server-mode
     * search caps its paging, so both modes can render a truncated snapshot - but the server-mode advice,
     * "narrow the filters on the server side", is meaningless when nothing was fetched from a server. What
     * actually shortens a local run is a narrower analysis scope (the project's Analysis scope properties) or
     * fewer enabled checks.
     *
     * <p>Pure and SWT-free by design, so it can be unit-tested without a display.
     *
     * @param localMode {@code true} when the snapshot came from a local BSL Language Server analysis
     * @return the message pattern to bind the counts into, never {@code null}
     */
    static String truncationMessage(boolean localMode)
    {
        return localMode ? Messages.IssuesView_Status_TruncatedLocal : Messages.IssuesView_Status_Truncated;
    }

    private void updateBanner()
    {
        GridData data = (GridData)bannerComposite.getLayoutData();
        LoadedIssues loaded = model.loaded();
        if (loaded != null && loaded.branchState().missingOnServer())
        {
            bannerLabel.setText(
                NLS.bind(Messages.IssuesView_BranchMissing, loaded.branchState().requestedBranch()));
            bannerLink.setText("<a>" + Messages.IssuesView_SendBranchToAnalysis + "</a>"); //$NON-NLS-1$ //$NON-NLS-2$
            data.exclude = false;
            bannerComposite.setVisible(true);
        }
        else
        {
            data.exclude = true;
            bannerComposite.setVisible(false);
        }
        bannerComposite.getParent().layout();
    }

    /**
     * Picks the project to work on when the user has not chosen one yet, preferring a 1C project.
     *
     * <p>The workspace of an EDT installation holds more than configuration projects (test fragments, plain
     * Java or documentation projects), and the projects come back in alphabetical order, so taking the first
     * open one would routinely bind the view to a project that has no BSL sources at all. An open project is
     * therefore only taken as-is if nothing 1C-shaped is open; the check itself stays cheap - a nature lookup
     * and, failing that, the existence of a {@code src} folder (see {@link #isOneCProject}) - because it runs
     * on the UI thread before every refresh.
     *
     * @return the preferred project, or {@code null} when the workspace has no open project at all
     */
    private static IProject firstOpenProject()
    {
        IProject firstOpen = null;
        for (IProject project : ResourcesPlugin.getWorkspace().getRoot().getProjects())
        {
            if (!project.isOpen())
            {
                continue;
            }
            if (isOneCProject(project))
            {
                return project;
            }
            if (firstOpen == null)
            {
                firstOpen = project;
            }
        }
        return firstOpen;
    }

    /**
     * Tells whether an open project looks like a 1C project this plug-in can analyze.
     *
     * <p>Recognizes the two EDT natures a 1C project carries - {@code V8ConfigurationNature} for a
     * configuration and {@code V8ExtensionNature} for an extension - and, as a fallback for a project whose
     * natures cannot be read (EDT not installed in this workbench, description not yet loaded), the
     * conventional {@code src} source folder a 1C project keeps its BSL modules in.
     *
     * <p>Package-private and taking the project as an argument so the headless test fragment can drive it
     * with real workspace projects. Never throws: an unreadable project simply is not preferred.
     *
     * @param project the open workspace project to test, not {@code null}
     * @return {@code true} when the project carries an EDT nature or has a {@code src} folder
     */
    static boolean isOneCProject(IProject project)
    {
        try
        {
            if (project.hasNature(V8_CONFIGURATION_NATURE) || project.hasNature(V8_EXTENSION_NATURE))
            {
                return true;
            }
        }
        catch (CoreException e)
        {
            // The project closed underneath us, or its description cannot be read: fall through to the
            // layout check, which needs neither.
        }
        return project.getFolder(SOURCE_FOLDER_NAME).exists();
    }

    @Override
    public void setFocus()
    {
        viewer.getControl().setFocus();
    }

    @Override
    public void dispose()
    {
        // Cancel any refresh or analysis still running for this view, so closing the view does not leave an
        // ownerless download, analyzer or scanner process behind.
        cancelRefresh();
        if (analysisJob != null)
        {
            analysisJob.cancel();
        }
        super.dispose();
    }

    /** Lists the open workspace projects as a drop-down of the toolbar's Project action. */
    private final class ProjectMenuCreator implements IMenuCreator
    {
        private Menu menu;

        @Override
        public void dispose()
        {
            if (menu != null && !menu.isDisposed())
            {
                menu.dispose();
                menu = null;
            }
        }

        @Override
        public Menu getMenu(Control parent)
        {
            dispose();
            menu = new Menu(parent);
            populate(menu);
            return menu;
        }

        @Override
        public Menu getMenu(Menu parent)
        {
            dispose();
            menu = new Menu(parent);
            populate(menu);
            return menu;
        }

        private void populate(Menu target)
        {
            for (IProject project : ResourcesPlugin.getWorkspace().getRoot().getProjects())
            {
                if (project.isOpen())
                {
                    addItem(target, project);
                }
            }
        }

        private void addItem(Menu target, IProject project)
        {
            MenuItem item = new MenuItem(target, SWT.RADIO);
            item.setText(project.getName());
            item.setSelection(project.equals(model.project()));
            item.addSelectionListener(SelectionListener.widgetSelectedAdapter(event ->
            {
                if (item.getSelection())
                {
                    selectProject(project);
                    refreshIssues();
                }
            }));
        }
    }

    /** Lists {@link SonarSeverity} values as check-box actions in the toolbar's Severity drop-down. */
    private final class SeverityMenuCreator implements IMenuCreator
    {
        private Menu menu;

        @Override
        public void dispose()
        {
            if (menu != null && !menu.isDisposed())
            {
                menu.dispose();
                menu = null;
            }
        }

        @Override
        public Menu getMenu(Control parent)
        {
            dispose();
            menu = new Menu(parent);
            populate(menu);
            return menu;
        }

        @Override
        public Menu getMenu(Menu parent)
        {
            dispose();
            menu = new Menu(parent);
            populate(menu);
            return menu;
        }

        private void populate(Menu target)
        {
            for (SonarSeverity severity : SonarSeverity.values())
            {
                Action action = new Action(severity.name(), IAction.AS_CHECK_BOX)
                {
                    @Override
                    public void run()
                    {
                        state.toggleSeverity(severity);
                        viewer.refresh();
                    }
                };
                action.setChecked(state.isSeverityEnabled(severity));
                new ActionContributionItem(action).fill(target, -1);
            }
        }
    }

    /** Lists {@link SonarIssueType} values as check-box actions in the toolbar's Type drop-down. */
    private final class TypeMenuCreator implements IMenuCreator
    {
        private Menu menu;

        @Override
        public void dispose()
        {
            if (menu != null && !menu.isDisposed())
            {
                menu.dispose();
                menu = null;
            }
        }

        @Override
        public Menu getMenu(Control parent)
        {
            dispose();
            menu = new Menu(parent);
            populate(menu);
            return menu;
        }

        @Override
        public Menu getMenu(Menu parent)
        {
            dispose();
            menu = new Menu(parent);
            populate(menu);
            return menu;
        }

        private void populate(Menu target)
        {
            for (SonarIssueType type : IssueFilterState.offeredTypes())
            {
                Action action = new Action(type.name(), IAction.AS_CHECK_BOX)
                {
                    @Override
                    public void run()
                    {
                        state.toggleType(type);
                        viewer.refresh();
                    }
                };
                action.setChecked(state.isTypeEnabled(type));
                new ActionContributionItem(action).fill(target, -1);
            }
        }
    }
}
