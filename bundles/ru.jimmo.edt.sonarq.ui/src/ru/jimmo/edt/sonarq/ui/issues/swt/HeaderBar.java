/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.util.List;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Layout;

import ru.jimmo.edt.sonarq.ui.issues.HeaderModel;
import ru.jimmo.edt.sonarq.ui.issues.HeaderPlan;
import ru.jimmo.edt.sonarq.ui.issues.HeaderPlan.StateForm;
import ru.jimmo.edt.sonarq.ui.issues.IssuesActions;
import ru.jimmo.edt.sonarq.ui.issues.IssuesMessages;
import ru.jimmo.edt.sonarq.ui.issues.ProjectOption;
import ru.jimmo.edt.sonarq.ui.issues.ScopeOption;
import ru.jimmo.edt.sonarq.ui.issues.ViewInput;

/** The first line: the project, the branch, the state and the buttons. */
final class HeaderBar extends Composite
{
    private static final int MARGIN = 10;

    private static final int GAP = 8;

    private static final int VERTICAL = 5;

    /** More branches than this are offered in a dialog with a filter. */
    private static final int MAX_MENU = 15;

    private final IssuesActions actions;

    private final FlatButton project;

    private final FlatButton scope;

    private final CutLabel state;

    private final FlatButton refresh;

    private final FlatButton settings;

    private HeaderModel model;

    private ViewInput input;

    /**
     * @param parent the parent, not {@code null}
     * @param icons the icons, not {@code null}
     * @param actions receives the actions of the user, not {@code null}
     */
    HeaderBar(Composite parent, IssueIcons icons, IssuesActions actions)
    {
        super(parent, SWT.NONE);
        this.actions = actions;
        project = new FlatButton(this, FlatButton.Kind.SELECTOR, icons);
        project.onPress(this::dropProjects);
        scope = new FlatButton(this, FlatButton.Kind.SELECTOR, icons);
        scope.onPress(this::dropScopes);
        state = new CutLabel(this);
        refresh = new FlatButton(this, FlatButton.Kind.PUSH, icons);
        refresh.onPress(this::refreshOrCancel);
        settings = new FlatButton(this, FlatButton.Kind.PUSH, icons);
        settings.setTexts(IssuesMessages.Action_Settings, ""); //$NON-NLS-1$
        settings.setIcon(IssueIcons.SETTINGS);
        settings.setToolTipText(IssuesMessages.Action_Settings);
        settings.onPress(actions::openSettings);
        setLayout(new Bar());
    }

    /**
     * @param newModel what to show, not {@code null}
     * @param newInput the alternatives of the menus, not {@code null}
     */
    void show(HeaderModel newModel, ViewInput newInput)
    {
        boolean sameChoices = input != null && input.projects().size() == newInput.projects().size()
            && input.scopes().size() == newInput.scopes().size();
        input = newInput;
        if (sameChoices && newModel.equals(model))
        {
            return;
        }
        model = newModel;
        select(project, model.project(), model.project(), model.project(), input.projects().size());
        scope.setVisible(model.scope() != null);
        if (model.scope() != null)
        {
            select(scope, model.scope(), model.shortScope(), model.scopeHint(), input.scopes().size());
        }
        refresh.setTexts(model.action(), ""); //$NON-NLS-1$
        refresh.setToolTipText(model.action());
        refresh.setEnabled(!model.stopping());
        refresh.setIcon(model.refreshing() ? IssueIcons.CANCEL : IssueIcons.REFRESH);
        layout(true);
    }

    private static void select(FlatButton button, String text, String brief, String hint, int choices)
    {
        button.setTexts(text, brief);
        button.setPassive(choices < 2);
        button.setToolTipText(hint.replace("&", "&&")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    private void dropProjects()
    {
        Menus.drop(project, input.projects(), ProjectOption::name,
            choice -> choice.name().equals(input.project()), choice -> actions.chooseProject(choice.id()));
    }

    private void dropScopes()
    {
        List<ScopeOption> scopes = input.scopes();
        if (scopes.size() > MAX_MENU)
        {
            ScopeOption chosen = new ScopeChooser(getShell(), scopes, input.scope()).choose();
            if (chosen != null && !chosen.equals(input.scope()))
            {
                actions.chooseScope(chosen.id());
            }
            return;
        }
        Menus.drop(scope, scopes, ScopeOption::label, choice -> choice.equals(input.scope()),
            choice -> actions.chooseScope(choice.id()));
    }

    private void refreshOrCancel()
    {
        if (model.refreshing())
        {
            actions.cancel();
        }
        else
        {
            actions.refresh();
        }
    }

    /** Places the parts as {@link HeaderPlan} decides. */
    private final class Bar extends Layout
    {
        @Override
        protected Point computeSize(Composite composite, int widthHint, int heightHint, boolean flushCache)
        {
            return new Point(widthHint != SWT.DEFAULT ? widthHint : 0, project.height() + 2 * VERTICAL);
        }

        @Override
        protected void layout(Composite composite, boolean flushCache)
        {
            if (model == null)
            {
                return;
            }
            state.setText("", model.stateHint(), model.dot()); //$NON-NLS-1$
            int width = composite.getClientArea().width - 2 * MARGIN;
            HeaderPlan.Needs needs = new HeaderPlan.Needs(project.widthOf(false) + GAP,
                model.scope() != null ? scope.widthOf(false) + GAP : 0, state.widthOf(model.state()) + GAP,
                state.widthOf(model.shortState()) + GAP, CutLabel.DOT_WIDTH + GAP, buttons(false),
                buttons(true));
            HeaderPlan plan = model.refreshing()
                ? HeaderPlan.running(width, needs, HeaderPlan.widestRunningState(state::widthOf) + GAP)
                : HeaderPlan.compute(width, needs);
            state.setText(switch (plan.state())
            {
                case LONG -> model.state();
                case SHORT -> model.shortState();
                case DOT -> ""; //$NON-NLS-1$
            }, model.stateHint(), model.dot());
            int right = width + MARGIN;
            right = placeRight(settings, plan.buttonsAsIcons(), right);
            right = placeRight(refresh, plan.buttonsAsIcons(), right);
            int left = MARGIN;
            left = placeLeft(project, left, plan.project() - GAP);
            int scopeWidth = plan.scope() - GAP;
            left = placeLeft(scope, left,
                scopeWidth < scope.widthOf(false) ? Math.min(scopeWidth, scope.widthOf(true)) : scopeWidth);
            int needed = plan.state() == StateForm.DOT ? CutLabel.DOT_WIDTH : state.widthOf(state.text());
            int height = state.computeSize(SWT.DEFAULT, SWT.DEFAULT).y;
            state.setBounds(left, VERTICAL + (project.height() - height) / 2,
                Math.max(0, Math.min(needed, right - left)), height);
        }

        private int buttons(boolean icons)
        {
            return refresh.widthOf(icons) + GAP + settings.widthOf(icons);
        }

        private int placeLeft(Control control, int left, int width)
        {
            control.setBounds(left, VERTICAL, Math.max(0, width), project.height());
            return width > 0 ? left + width + GAP : left;
        }

        private int placeRight(FlatButton button, boolean icon, int right)
        {
            button.setShortForm(icon);
            int width = button.widthOf(icon);
            button.setBounds(right - width, VERTICAL, width, project.height());
            return right - width - GAP;
        }
    }
}
