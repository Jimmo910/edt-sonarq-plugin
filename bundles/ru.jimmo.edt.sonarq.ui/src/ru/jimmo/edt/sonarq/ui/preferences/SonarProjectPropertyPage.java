/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.Adapters;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.action.LegacyActionTools;
import org.eclipse.jface.viewers.CheckboxTreeViewer;
import org.eclipse.jface.viewers.ITreeContentProvider;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.dialogs.PropertyPage;
import org.osgi.service.prefs.BackingStoreException;

import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.core.binding.RepositoryFacts;
import ru.jimmo.edt.sonarq.core.scope.SubsystemNode;
import ru.jimmo.edt.sonarq.core.scope.SubsystemTreeReader;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;
import ru.jimmo.edt.sonarq.ui.session.SessionManager;
import ru.jimmo.edt.sonarq.ui.settings.ProjectBindingStore;
import ru.jimmo.edt.sonarq.ui.settings.ServerlessWork;
import ru.jimmo.edt.sonarq.ui.settings.SonarConnectionFactory;

/**
 * The SonarQube project of a workspace project, and the scope of the checks without a server: the base branch and the
 * subsystems.
 *
 * <p>Git, the subsystem tree and the server are read in background jobs, which are cancelled when the page is
 * closed.
 */
public class SonarProjectPropertyPage extends PropertyPage
{
    private static final int SUBSYSTEM_TREE_HEIGHT = 120;

    private Display display;

    private ScrolledPage page;

    private Text projectKeyText;

    private Text branchText;

    private Text prefixText;

    private Button findButton;

    private Label findResultLabel;

    private Combo baseBranchCombo;

    private CheckboxTreeViewer subsystemViewer;

    private SubsystemSelection subsystemSelection;

    private Path projectRoot;

    private Job fillJob;

    private Job branchesJob;

    private Job subsystemsJob;

    @Override
    protected Control createContents(Composite parent)
    {
        noDefaultAndApplyButton();
        display = parent.getDisplay();
        page = new ScrolledPage(parent);
        IPath location = getProject().getLocation();
        projectRoot = location == null ? null : Path.of(location.toOSString());
        ProjectBinding binding = new ProjectBindingStore().loadExplicit(getProject());
        ScrolledPage.hint(page.content(), describeBinding(binding));
        createBindingGroup();
        ScrolledPage.Details scope =
            page.new Details(page.content(), Messages.PropertyPage_ScopeMore, Messages.PropertyPage_ScopeLess, 2);
        createScope(scope.area());

        // Only the settings of the project itself: OK writes the fields back to the project.
        projectKeyText.setText(binding.projectKey());
        branchText.setText(binding.branchOverride());
        prefixText.setText(binding.pathPrefix());
        baseBranchCombo.setText(binding.baseBranch());
        subsystemSelection = new SubsystemSelection(binding.subsystems());
        scope.show(!binding.baseBranch().isEmpty() || !binding.subsystems().isEmpty());
        loadBranches();
        loadSubsystems();
        return page.control();
    }

    private String describeBinding(ProjectBinding explicit)
    {
        return BindingInWords.describe(explicit, new ProjectBindingStore().load(getProject()),
            new ServerlessWork().isFor(getProject().getName()), new SonarConnectionFactory().baseUrl().isPresent());
    }

    private void createBindingGroup()
    {
        Group group = page.group(Messages.PropertyPage_BindingGroup, 2);
        projectKeyText = field(group, Messages.PropertyPage_ProjectKey, Messages.PropertyPage_ProjectKey_Hint);
        prefixText = field(group, Messages.PropertyPage_PathPrefix, Messages.PropertyPage_PathPrefix_Hint);
        findButton = new Button(group, SWT.PUSH);
        findButton.setText(Messages.PropertyPage_FindKey);
        findButton.setEnabled(projectRoot != null);
        findButton.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> fill()));
        findResultLabel = new Label(group, SWT.WRAP);
        findResultLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        branchText = field(group, Messages.PropertyPage_Branch, ""); //$NON-NLS-1$
        ScrolledPage.hint(group, Messages.PropertyPage_BranchHint);
    }

    private static Text field(Composite parent, String label, String hint)
    {
        new Label(parent, SWT.NONE).setText(label);
        Text text = new Text(parent, SWT.BORDER);
        text.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        text.setMessage(hint);
        return text;
    }

    /**
     * Builds the scope of the checks without a server: an editable list of the local branches and a tree of the
     * subsystems. Both are filled later, by background jobs.
     *
     * @param group the parent with two columns, not {@code null}
     */
    private void createScope(Composite group)
    {
        new Label(group, SWT.NONE).setText(Messages.PropertyPage_BaseBranch);
        baseBranchCombo = new Combo(group, SWT.DROP_DOWN);
        baseBranchCombo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        Label baseBranchHint = new Label(group, SWT.WRAP);
        baseBranchHint.setText(Messages.PropertyPage_BaseBranchHint);
        baseBranchHint.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));

        new Label(group, SWT.NONE).setText(Messages.PropertyPage_Subsystems);
        Button refreshButton = new Button(group, SWT.PUSH);
        refreshButton.setText(Messages.PropertyPage_RefreshSubsystems);
        refreshButton.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> loadSubsystems()));

        subsystemViewer = new CheckboxTreeViewer(group, SWT.BORDER);
        subsystemViewer.setContentProvider(new ITreeContentProvider()
        {
            @Override
            public Object[] getElements(Object inputElement)
            {
                return ((List<?>)inputElement).toArray();
            }

            @Override
            public Object[] getChildren(Object parentElement)
            {
                return ((SubsystemNode)parentElement).children().toArray();
            }

            @Override
            public Object getParent(Object element)
            {
                return null;
            }

            @Override
            public boolean hasChildren(Object element)
            {
                return !((SubsystemNode)element).children().isEmpty();
            }
        });
        subsystemViewer.setLabelProvider(new LabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                SubsystemNode node = (SubsystemNode)element;
                return subsystemSelection.isMissing(node)
                    ? NLS.bind(Messages.PropertyPage_SubsystemMissing, node.name()) : node.name();
            }
        });
        GridData treeData = new GridData(SWT.FILL, SWT.FILL, true, true, 2, 1);
        treeData.heightHint = SUBSYSTEM_TREE_HEIGHT;
        subsystemViewer.getTree().setLayoutData(treeData);

        Label subsystemsHint = new Label(group, SWT.WRAP);
        subsystemsHint.setText(Messages.PropertyPage_SubsystemsHint);
        subsystemsHint.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
    }

    /** Reads the local branches and offers them in the combo; without git the free text still works. */
    private void loadBranches()
    {
        if (projectRoot == null)
        {
            return;
        }
        Path folder = projectRoot;
        branchesJob = schedule(Messages.PropertyPage_BaseBranch, monitor ->
        {
            List<String> names = localBranchNames(folder);
            inPage(monitor, () -> showBranches(names));
        });
    }

    private void showBranches(List<String> names)
    {
        // Setting the items clears the text, which may be the stored value or what the user is typing.
        String text = baseBranchCombo.getText();
        Point selection = baseBranchCombo.getSelection();
        baseBranchCombo.setItems(names.toArray(new String[0]));
        baseBranchCombo.setText(text);
        baseBranchCombo.setSelection(selection);
    }

    /** Reads the subsystem tree; what is checked by the time it is there stays checked. */
    private void loadSubsystems()
    {
        if (projectRoot == null)
        {
            return;
        }
        cancel(subsystemsJob);
        Path folder = projectRoot;
        subsystemsJob = schedule(Messages.PropertyPage_Subsystems, monitor ->
        {
            List<SubsystemNode> roots = SubsystemTreeReader.read(folder);
            inPage(monitor, () -> showSubsystems(roots));
        });
    }

    private void showSubsystems(List<SubsystemNode> roots)
    {
        SubsystemSelection.Tree tree = subsystemSelection.show(roots, checkedSubsystemNames());
        subsystemViewer.setInput(tree.roots());
        subsystemViewer.setCheckedElements(tree.checked().toArray());
    }

    private static Job schedule(String name, Consumer<IProgressMonitor> work)
    {
        Job job = Job.create(LegacyActionTools.removeMnemonics(name), monitor ->
        {
            try
            {
                work.accept(monitor);
                return Status.OK_STATUS;
            }
            catch (OperationCanceledException e)
            {
                return Status.CANCEL_STATUS;
            }
            catch (RuntimeException e)
            {
                // The page works without this data, so there is no reason for an error dialog.
                SonarqPlugin.getInstance().getLog().error(e.toString(), e);
                return Status.OK_STATUS;
            }
        });
        job.setSystem(true);
        job.schedule();
        return job;
    }

    /** Runs an update in the UI thread unless the job was cancelled or the page is closed by then. */
    private void inPage(IProgressMonitor monitor, Runnable update)
    {
        if (display.isDisposed())
        {
            return;
        }
        display.asyncExec(() ->
        {
            if (!monitor.isCanceled() && !findResultLabel.isDisposed())
            {
                update.run();
            }
        });
    }

    private static void cancel(Job job)
    {
        if (job != null)
        {
            job.cancel();
        }
    }

    @Override
    public void dispose()
    {
        cancel(fillJob);
        cancel(branchesJob);
        cancel(subsystemsJob);
        super.dispose();
    }

    /**
     * Collects the names of the currently checked subsystem tree elements.
     *
     * @return the checked subsystem names, never {@code null}
     */
    private List<String> checkedSubsystemNames()
    {
        List<String> names = new ArrayList<>();
        for (Object element : subsystemViewer.getCheckedElements())
        {
            names.add(((SubsystemNode)element).name());
        }
        return names;
    }

    /**
     * Lists the local branch names of the git repository containing {@code projectRoot}.
     *
     * @param projectRoot the EDT project location, not {@code null}
     * @return the names, never {@code null}; empty without a readable repository
     */
    private static List<String> localBranchNames(Path projectRoot)
    {
        Optional<RepositoryFacts> repository = RepositoryFacts.read(projectRoot);
        try
        {
            return repository.isEmpty() ? List.of() : repository.get().localBranches();
        }
        catch (IOException e)
        {
            return List.of();
        }
    }

    private IProject getProject()
    {
        return Adapters.adapt(getElement(), IProject.class);
    }

    private void fill()
    {
        // The factory reads the secure storage, so it is called by the job and not here.
        BindingFill fill = new BindingFill(new SonarConnectionFactory()::create, projectRoot);
        new BindingFillFlow(new PageForm(), fill, getProject().getName()).start();
    }

    /** The binding fields of this page. */
    private final class PageForm implements BindingFillFlow.Form
    {
        @Override
        public BindingFill.Fields fields()
        {
            return new BindingFill.Fields(projectKeyText.getText().trim(), prefixText.getText().trim());
        }

        @Override
        public void setFields(BindingFill.Fields fields)
        {
            projectKeyText.setText(fields.projectKey());
            prefixText.setText(fields.pathPrefix());
        }

        @Override
        public void setLocked(boolean locked)
        {
            findButton.setEnabled(!locked);
            projectKeyText.setEnabled(!locked);
            prefixText.setEnabled(!locked);
            // Disables OK of the dialog.
            setValid(!locked);
        }

        @Override
        public void showResult(String text)
        {
            SonarProjectPropertyPage.this.showResult(text);
        }

        @Override
        public BindingCandidate choose(BindingFill.Outcome outcome)
        {
            BindingCandidate chosen =
                new SonarProjectChooser(getShell(), outcome.question(), outcome.choices()).choose();
            return findResultLabel.isDisposed() ? null : chosen;
        }

        @Override
        public void inBackground(Function<IProgressMonitor, BindingFill.Outcome> work,
            Consumer<BindingFill.Outcome> then)
        {
            fillJob = schedule(Messages.PropertyPage_FindKey, monitor ->
            {
                BindingFill.Outcome outcome = work.apply(monitor);
                inPage(monitor, () -> then.accept(outcome));
            });
        }
    }

    private void showResult(String text)
    {
        findResultLabel.setText(LegacyActionTools.escapeMnemonics(text));
        page.reflow();
    }

    @Override
    public boolean performOk()
    {
        ProjectBinding binding = new ProjectBinding(projectKeyText.getText().trim(),
            branchText.getText().trim(), prefixText.getText().trim(),
            baseBranchCombo.getText().trim(), subsystemSelection.names(checkedSubsystemNames()));
        ProjectBindingStore store = new ProjectBindingStore();
        if (binding.equals(store.loadExplicit(getProject())))
        {
            // Nothing is written to the repository of the user without a need.
            return true;
        }
        try
        {
            store.save(getProject(), binding);
        }
        catch (BackingStoreException e)
        {
            SonarqPlugin.getInstance().getLog().error(e.getMessage(), e);
            return false;
        }
        SessionManager.getInstance().ifPresent(SessionManager::settingsChanged);
        return true;
    }
}
